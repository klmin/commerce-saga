package com.klmin.commerce.authservice.auth.adapter.out.persistence;

import com.klmin.commerce.authservice.auth.application.port.out.BackChannelLogoutRetryPort;
import org.springframework.jdbc.core.ResultSetExtractor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

/** 다시 보낼 Back-Channel Logout 목록 {@code backchannel_logout_retry} (V5, ADR 0035) */
@Component
class BackChannelLogoutRetryJdbcAdapter implements BackChannelLogoutRetryPort {

    private static final ResultSetExtractor<Optional<PendingLogout>> FIRST = rs -> rs.next()
            ? Optional.of(new PendingLogout(rs.getLong("id"), rs.getString("client_id"),
            rs.getObject("user_id", UUID.class), rs.getString("sid"), rs.getInt("attempts"),
            rs.getTimestamp("deadline").toInstant()))
            : Optional.empty();

    private final JdbcClient jdbc;

    BackChannelLogoutRetryJdbcAdapter(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public void save(String clientId, UUID userId, String sid, Instant nextAttemptAt, Instant deadline, Instant now) {
        jdbc.sql("""
                        insert into backchannel_logout_retry (client_id, user_id, sid, next_attempt_at, deadline, created_at)
                        values (?, ?, ?, ?, ?, ?)
                        """)
                .param(clientId)
                .param(userId)
                .param(sid)
                .param(Timestamp.from(nextAttemptAt))
                .param(Timestamp.from(deadline))
                .param(Timestamp.from(now))
                .update();
    }

    // 고르기·잠그기·미루기를 한 문장으로 한다(자동 커밋). 다른 인스턴스가 잠근 행은 건너뛰고, 미룬 뒤에는 lease 가 지나야 다시 집힌다
    @Override
    public Optional<PendingLogout> claimNext(Instant now, Instant leaseUntil) {
        return jdbc.sql("""
                        update backchannel_logout_retry
                        set attempts = attempts + 1, next_attempt_at = ?
                        where id = (select id from backchannel_logout_retry
                                    where next_attempt_at <= ?
                                    order by next_attempt_at
                                    limit 1
                                    for update skip locked)
                        returning id, client_id, user_id, sid, attempts, deadline
                        """)
                .param(Timestamp.from(leaseUntil))
                .param(Timestamp.from(now))
                .query(FIRST);
    }

    @Override
    public void reschedule(long id, int attempts, Instant nextAttemptAt) {
        jdbc.sql("update backchannel_logout_retry set next_attempt_at = ? where id = ? and attempts = ?")
                .param(Timestamp.from(nextAttemptAt))
                .param(id)
                .param(attempts)
                .update();
    }

    @Override
    public void delete(long id, int attempts) {
        jdbc.sql("delete from backchannel_logout_retry where id = ? and attempts = ?")
                .param(id)
                .param(attempts)
                .update();
    }
}
