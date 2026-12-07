package com.klmin.commerce.outbox;

import org.apache.kafka.clients.producer.ProducerRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.SendResult;
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * 폴링 방식 outbox relay. 한 트랜잭션에서
 * <ol>
 *   <li>outbox 행을 {@code FOR UPDATE SKIP LOCKED} 로 잠가 가져오고 (다른 인스턴스와 같은 행을 나눠 갖지 않음)</li>
 *   <li>Kafka 로 보낸 뒤 모든 ack 를 기다리고</li>
 *   <li>보낸 행을 지운다</li>
 * </ol>
 * 전송이 하나라도 실패하면 롤백되어 행이 남고 다음 주기에 다시 보낸다.
 * ack 를 받은 뒤 삭제 전에 죽으면 같은 메시지가 다시 나간다(at-least-once). 컨슈머가 멱등으로 처리한다.
 * <p>
 * 순서 (ADR 0004, 2026-12-06 보강):
 * <ul>
 *   <li>인스턴스가 여럿이어도 보내는 쪽은 한 번에 하나다. 배치 트랜잭션 첫 줄에서 advisory lock 을 시도하고,
 *       못 잡으면 그 주기를 건너뛴다. 그렇지 않으면 A 가 앞 메시지를 보내는 동안 B 가 같은 키의 뒤 메시지를
 *       {@code SKIP LOCKED} 로 가져가 먼저 보낼 수 있다. 트랜잭션 잠금이라 인스턴스가 죽어도 연결이 끊기며 풀린다</li>
 *   <li>{@code created_at} 은 {@link OutboxWriter} 가 INSERT 하는 시각(clock_timestamp)이다. 같은 애그리거트를
 *       바꾸는 트랜잭션은 그 행 락으로 하나씩 쓰므로, 같은 키 안에서는 이 순서가 커밋 순서와 같다.
 *       같은 시각이면 id(UUIDv7, 만든 순서)로 정한다</li>
 * </ul>
 * 남는 한계: 락을 공유하지 않는 서로 다른 트랜잭션 사이(키가 다르면 순서 약속도 없다)와 처리량(보내는 인스턴스 하나).
 * 커밋 순서를 그대로 따르는 것은 Debezium relay 다.
 */
public class SchedulerOutboxRelay {

    private static final Logger log = LoggerFactory.getLogger(SchedulerOutboxRelay.class);

    /** 서비스마다 DB 가 따로라 같은 서비스의 인스턴스끼리만 경쟁한다. 값은 "outbox" 의 ASCII */
    static final long RELAY_LOCK_KEY = 0x6f7574626f78L;

    private static final String TRY_LOCK = "select pg_try_advisory_xact_lock(:key)";

    private static final String SELECT = """
            select id, aggregatetype, aggregateid, type, payload::text as payload, traceparent
            from outbox
            order by created_at, id
            limit :limit
            for update skip locked
            """;

    private final JdbcClient jdbc;
    private final KafkaTemplate<String, String> kafka;
    private final TransactionTemplate tx;
    private final OutboxRelayProperties props;
    private final OutboxTraceContext traceContext;

    public SchedulerOutboxRelay(JdbcClient jdbc, KafkaTemplate<String, String> kafka, TransactionTemplate tx,
                                OutboxRelayProperties props) {
        this(jdbc, kafka, tx, props, OutboxTraceContext.NONE);
    }

    /** @param traceContext 행마다 넣은 시점의 trace 문맥을 되살려 보낸다 (보내는 span 이 원래 trace 에 붙는다) */
    public SchedulerOutboxRelay(JdbcClient jdbc, KafkaTemplate<String, String> kafka, TransactionTemplate tx,
                                OutboxRelayProperties props, OutboxTraceContext traceContext) {
        this.jdbc = jdbc;
        this.kafka = kafka;
        this.tx = tx;
        this.props = props;
        this.traceContext = traceContext;
    }

    /** 스케줄러가 주기적으로 부른다. 실패는 로그만 남기고 다음 주기에 다시 시도한다 */
    public void relayOnSchedule() {
        try {
            relay();
        } catch (RuntimeException e) {
            log.warn("outbox relay 실패, 다음 주기에 다시 시도: {}", e.toString());
        }
    }

    /** @return 발행하고 삭제한 행 수 */
    public int relay() {
        Integer count = tx.execute(status -> relayBatch());
        return count == null ? 0 : count;
    }

    private int relayBatch() {
        Boolean leader = jdbc.sql(TRY_LOCK).param("key", RELAY_LOCK_KEY).query(Boolean.class).single();
        if (!Boolean.TRUE.equals(leader)) {
            return 0; // 다른 인스턴스가 보내는 중. 다음 주기에 다시 본다
        }
        // SKIP LOCKED 는 남겨 둔다: 잠금을 모르는 옛 버전과 섞여 도는 배포 중에도 같은 행을 두 번 보내지 않는다
        List<OutboxRow> rows = jdbc.sql(SELECT)
                .param("limit", props.batchSize())
                .query(OutboxRow.class)
                .list();
        if (rows.isEmpty()) {
            return 0;
        }

        // 순서대로 보내고(프로듀서 멱등성으로 파티션 안 순서 유지) ack 는 한꺼번에 기다린다
        List<CompletableFuture<SendResult<String, String>>> futures = new ArrayList<>(rows.size());
        for (OutboxRow row : rows) {
            // agent 는 보낼 때의 현재 문맥으로 헤더 traceparent 를 쓴다. 넣은 시점의 문맥을 현재로 두어 원래 trace 를 잇는다
            traceContext.runWithin(row.traceparent(), () -> futures.add(kafka.send(toRecord(row))));
        }
        for (CompletableFuture<SendResult<String, String>> future : futures) {
            await(future);
        }

        List<UUID> ids = rows.stream().map(OutboxRow::id).toList();
        jdbc.sql("delete from outbox where id in (:ids)")
                .param("ids", ids)
                .update();
        log.debug("outbox {}건 발행", rows.size());
        return rows.size();
    }

    private void await(CompletableFuture<SendResult<String, String>> future) {
        try {
            future.get(props.sendTimeout().toMillis(), TimeUnit.MILLISECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("outbox 발행 대기 중 인터럽트", e);
        } catch (ExecutionException | TimeoutException e) {
            throw new IllegalStateException("outbox 발행 실패", e);
        }
    }

    private static ProducerRecord<String, String> toRecord(OutboxRow row) {
        ProducerRecord<String, String> record =
                new ProducerRecord<>(row.aggregatetype(), row.aggregateid(), row.payload());
        record.headers().add("id", row.id().toString().getBytes(StandardCharsets.UTF_8));
        record.headers().add("type", row.type().getBytes(StandardCharsets.UTF_8));
        // 넣을 때의 trace 문맥을 그대로 넘긴다. 받는 쪽 리스너 span 이 이어받는다 (agent 가 없을 때도 같은 헤더)
        if (row.traceparent() != null) {
            record.headers().add("traceparent", row.traceparent().getBytes(StandardCharsets.UTF_8));
        }
        return record;
    }

    record OutboxRow(UUID id, String aggregatetype, String aggregateid, String type, String payload,
                     String traceparent) {
    }
}
