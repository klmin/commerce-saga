package com.klmin.commerce.authservice.auth.application.port.out;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** 전달에 실패한 Back-Channel Logout 을 다시 보낼 목록 (ADR 0035) */
public interface BackChannelLogoutRetryPort {

    void save(String clientId, UUID userId, String sid, Instant nextAttemptAt, Instant deadline, Instant now);

    /**
     * {@code next_attempt_at <= now} 인 행을 오래된 것부터 {@code limit} 개 집어 {@code attempts} 를 하나 올리고
     * {@code next_attempt_at} 을 {@code leaseUntil} 로 미룬다(한 문장, 다른 인스턴스는 건너뛴다). 보내다 죽으면 lease 뒤에 다시 집힌다
     */
    List<PendingLogout> claimDue(Instant now, int limit, Instant leaseUntil);

    void reschedule(long id, Instant nextAttemptAt);

    void delete(long id);

    record PendingLogout(long id, String clientId, UUID userId, String sid, int attempts, Instant deadline) {
    }
}
