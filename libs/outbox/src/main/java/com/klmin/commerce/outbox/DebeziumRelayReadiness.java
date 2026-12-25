package com.klmin.commerce.outbox;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * Debezium relay 모드에서 outbox 에 써도 되는지: 이 DB 에 logical replication slot 이 있고, outbox 테이블이
 * publication 에 들어 있어야 한다. 둘 중 하나라도 없을 때 넣고 바로 지운 행은 커넥터가 읽지 못한다.
 * <p>
 * slot 은 만드는 중에도 {@code pg_replication_slots} 에 보인다. 그때 돌던 트랜잭션이 모두 끝나야 읽기 시작점이 정해지므로,
 * 그 트랜잭션이 slot 을 보고 쓴 행은 시작점보다 앞이라 발행되지 않는다. 그래서 시작점({@code confirmed_flush_lsn})이
 * 정해진 slot 만 준비된 것으로 본다. 시작점이 정해진 것을 본 트랜잭션은 그 뒤에 커밋하므로 읽힌다.
 * <p>
 * 준비된 뒤에는 {@code ttl} 동안 결과를 재사용하고(쓰기마다 조회하지 않게), 준비 전에는 매번 조회한다(slot 이 생기면 바로 풀리게).
 * slot 을 지우면(커넥터 삭제 등) ttl 안에 다시 막힌다.
 */
final class DebeziumRelayReadiness implements RelayReadiness {

    private static final String QUERY = """
            select exists (select 1 from pg_replication_slots
                           where database = current_database() and slot_type = 'logical'
                             and confirmed_flush_lsn is not null)
               and exists (select 1 from pg_publication_tables
                           where schemaname = current_schema() and tablename = 'outbox')
            """;

    private final JdbcClient jdbc;
    private final Clock clock;
    private final Duration ttl;
    private Instant readyUntil = Instant.MIN;

    DebeziumRelayReadiness(JdbcClient jdbc) {
        this(jdbc, Clock.systemUTC(), Duration.ofSeconds(5));
    }

    DebeziumRelayReadiness(JdbcClient jdbc, Clock clock, Duration ttl) {
        this.jdbc = jdbc;
        this.clock = clock;
        this.ttl = ttl;
    }

    @Override
    public synchronized boolean ready() {
        Instant now = clock.instant();
        if (now.isBefore(readyUntil)) {
            return true;
        }
        boolean ready = Boolean.TRUE.equals(jdbc.sql(QUERY).query(Boolean.class).single());
        readyUntil = ready ? now.plus(ttl) : Instant.MIN;
        return ready;
    }
}
