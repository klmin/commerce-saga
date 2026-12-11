package com.klmin.commerce.authservice.auth.application.port.out;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

/** 전달에 실패한 Back-Channel Logout 을 다시 보낼 목록 (ADR 0035) */
public interface BackChannelLogoutRetryPort {

    void save(String clientId, UUID userId, String sid, Instant nextAttemptAt, Instant deadline, Instant now);

    /**
     * {@code next_attempt_at <= now} 인 가장 오래된 행 하나를 집어 {@code attempts} 를 하나 올리고 {@code next_attempt_at} 을
     * {@code leaseUntil} 로 미룬다(한 문장, 다른 인스턴스가 잠근 행은 건너뛴다). 한 행씩 집으므로 lease 는 그 행 하나를 보내는 동안만
     * 버티면 된다. 보내다 죽으면 lease 뒤에 다시 집힌다
     */
    Optional<PendingLogout> claimNext(Instant now, Instant leaseUntil);

    /** 집을 때의 {@code attempts} 가 그대로일 때만(lease 가 지나 다른 인스턴스가 다시 집지 않았을 때만) 미룬다 */
    void reschedule(long id, int attempts, Instant nextAttemptAt);

    /** 집을 때의 {@code attempts} 가 그대로일 때만 지운다 */
    void delete(long id, int attempts);

    /**
     * @param attempts 이 행을 집은 횟수. 집을 때마다 오르므로 미루기·지우기에서 "내가 집은 그 행"인지 확인하는 표로도 쓴다
     */
    record PendingLogout(long id, String clientId, UUID userId, String sid, int attempts, Instant deadline) {
    }
}
