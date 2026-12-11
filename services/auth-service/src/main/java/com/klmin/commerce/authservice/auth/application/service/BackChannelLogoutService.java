package com.klmin.commerce.authservice.auth.application.service;

import com.klmin.commerce.authservice.auth.application.port.in.RetryBackChannelLogoutUseCase;
import com.klmin.commerce.authservice.auth.application.port.out.BackChannelLogoutPort;
import com.klmin.commerce.authservice.auth.application.port.out.BackChannelLogoutRetryPort;
import com.klmin.commerce.authservice.auth.application.port.out.BackChannelLogoutRetryPort.PendingLogout;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

/**
 * 로그인을 끝냈다고 Gateway 에 알린다 (OIDC Back-Channel Logout, ADR 0034) 그리고 실패하면 다시 보낸다 (ADR 0035).
 * <ul>
 *   <li>로그아웃 요청 안에서 클라이언트마다 한 번 보낸다. 실패해도 로그아웃은 성공이다</li>
 *   <li>실패한 알림은 목록에 남기고 스케줄러가 간격을 늘려 가며(2초부터 두 배, 최대 {@code max-backoff}) 다시 보낸다.
 *       로그아웃 + access token 수명이 지나면 그만둔다: 그때는 Gateway 세션의 갱신이 거절되어 이미 끝났다</li>
 *   <li>{@code sid} 없는(sub 만, 그 사용자의 모든 로그인) 알림은 다시 보내지 않는다. 늦게 닿으면 로그아웃 뒤에 새로 한
 *       로그인까지 끝낸다. {@code sid} 는 지운 SSO 세션의 것이라 그 뒤의 로그인과 겹치지 않는다</li>
 * </ul>
 */
@Service
public class BackChannelLogoutService implements RetryBackChannelLogoutUseCase {

    static final Duration FIRST_BACKOFF = Duration.ofSeconds(2);
    private static final Logger log = LoggerFactory.getLogger(BackChannelLogoutService.class);

    private final BackChannelLogoutPort sender;
    private final BackChannelLogoutRetryPort retries;
    private final Clock clock;
    private final MeterRegistry meters;
    private final Duration giveUpAfter;
    private final Duration maxBackoff;
    private final Duration lease;
    private final int batchSize;

    public BackChannelLogoutService(BackChannelLogoutPort sender, BackChannelLogoutRetryPort retries, Clock clock,
                                    MeterRegistry meters,
                                    @Value("${auth.oauth.access-token-ttl:15m}") Duration giveUpAfter,
                                    @Value("${auth.oauth.backchannel-logout.retry.max-backoff:60s}") Duration maxBackoff,
                                    @Value("${auth.oauth.backchannel-logout.retry.lease:30s}") Duration lease,
                                    @Value("${auth.oauth.backchannel-logout.retry.batch-size:50}") int batchSize) {
        this.sender = sender;
        this.retries = retries;
        this.clock = clock;
        this.meters = meters;
        this.giveUpAfter = giveUpAfter;
        this.maxBackoff = maxBackoff;
        this.lease = lease;
        this.batchSize = batchSize;
    }

    /**
     * @param userId 로그아웃한 사용자
     * @param sid    끝난 SSO 세션 식별자. null 이면 그 사용자의 모든 로그인(다시 보내지 않는다)
     */
    public void loggedOut(UUID userId, String sid) {
        for (String clientId : sender.clients()) {
            if (sender.send(clientId, userId, sid)) {
                continue;
            }
            if (sid == null) {
                count(clientId, "not_retried");
                continue;
            }
            queue(clientId, userId, sid);
        }
    }

    /**
     * 다시 보낼 목록에 남긴다. 남기기가 실패해도(DB 장애) 예외를 던지지 않는다: 로그아웃은 이미 끝났고 뒤의 처리(다른 클라이언트
     * 알림, OIDC 로그아웃의 세션 무효화)가 이어져야 한다. 이 알림만 예전처럼 access token 이 끝날 때(최대 15분) 끝난다
     */
    private void queue(String clientId, UUID userId, String sid) {
        Instant now = clock.instant();
        try {
            retries.save(clientId, userId, sid, now.plus(FIRST_BACKOFF), now.plus(giveUpAfter), now);
            count(clientId, "queued");
        } catch (RuntimeException e) {
            count(clientId, "queue_failed");
            log.warn("Back-Channel 로그아웃을 다시 보낼 목록에 남기지 못함: client={} userId={}", clientId, userId, e);
        }
    }

    /** 한 행씩 집어 보낸다: 집은 행의 lease 는 그 행 하나를 보내는 동안(최대 연결 1초 + 응답 2초)만 버티면 된다 */
    @Override
    public int retryDue() {
        int handled = 0;
        while (handled < batchSize) {
            Instant now = clock.instant();
            Optional<PendingLogout> next = retries.claimNext(now, now.plus(lease));
            if (next.isEmpty()) {
                break;
            }
            retry(next.get());
            handled++;
        }
        return handled;
    }

    private void retry(PendingLogout pending) {
        Instant now = clock.instant();
        if (!now.isBefore(pending.deadline())) {
            retries.delete(pending.id(), pending.attempts());
            count(pending.clientId(), "expired");
            log.warn("Back-Channel 로그아웃 다시 보내기 그만둠(access token 수명 지남): client={} userId={} 시도 {}번",
                    pending.clientId(), pending.userId(), pending.attempts());
            return;
        }
        if (sender.send(pending.clientId(), pending.userId(), pending.sid())) {
            retries.delete(pending.id(), pending.attempts());
            count(pending.clientId(), "delivered");
            log.info("Back-Channel 로그아웃 다시 보내 전달: client={} userId={} 시도 {}번",
                    pending.clientId(), pending.userId(), pending.attempts());
            return;
        }
        retries.reschedule(pending.id(), pending.attempts(), now.plus(backoff(pending.attempts())));
    }

    /** 다시 보낸 횟수 n(1부터) 뒤의 간격: 2초 × 2^n, 최대 max-backoff */
    Duration backoff(int attempts) {
        int shift = Math.min(Math.max(attempts, 0), 20);
        Duration next = FIRST_BACKOFF.multipliedBy(1L << shift);
        return next.compareTo(maxBackoff) > 0 ? maxBackoff : next;
    }

    private void count(String clientId, String result) {
        Counter.builder("auth.backchannel.logout.retry")
                .description("Back-Channel Logout 다시 보내기 (ADR 0035)")
                .tag("client", clientId).tag("result", result).register(meters).increment();
    }
}
