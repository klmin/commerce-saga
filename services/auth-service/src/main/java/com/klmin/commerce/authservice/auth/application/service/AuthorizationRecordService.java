package com.klmin.commerce.authservice.auth.application.service;

import com.klmin.commerce.authservice.auth.application.port.in.ManageAuthorizationsUseCase;
import com.klmin.commerce.authservice.auth.application.port.out.AuthorizationRecordPort;
import com.klmin.commerce.authservice.auth.application.port.out.BackChannelLogoutPort;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Duration;
import java.util.UUID;

/**
 * SAS 인가 기록 정리 (ADR 0017). 인가 기록은 로그인·갱신마다 쌓이므로 끝난 행을 주기적으로 지우고,
 * SSO 로그아웃 때는 그 사용자의 행을 바로 지운다.
 */
@Service
public class AuthorizationRecordService implements ManageAuthorizationsUseCase {

    private static final Logger log = LoggerFactory.getLogger(AuthorizationRecordService.class);

    private final AuthorizationRecordPort records;
    private final BackChannelLogoutPort backChannel;
    private final Clock clock;
    private final Duration retention;

    public AuthorizationRecordService(AuthorizationRecordPort records, BackChannelLogoutPort backChannel, Clock clock,
                                @Value("${auth.oauth.authorization-retention:1d}") Duration retention) {
        this.records = records;
        this.backChannel = backChannel;
        this.clock = clock;
        this.retention = retention;
    }

    /**
     * 그 사용자의 인가 기록을 모두 지우고 Gateway 에 그 사용자의 로그인을 모두 끝내라고 알린다(sid 없이 sub 만, ADR 0034).
     * 알림은 지우기가 커밋된 뒤에 보낸다: 트랜잭션 안에서 보내면 롤백돼도 Gateway 세션은 이미 지워진다
     */
    @Override
    public void revokeAll(UUID userId) {
        int deleted = records.deleteByPrincipal(userId.toString());
        log.info("SSO 로그아웃: 인가 기록 {}건 삭제 (userId={})", deleted, userId);
        backChannel.loggedOut(userId, null);
    }

    @Override
    @Transactional
    public int cleanupExpired() {
        int deleted = records.deleteExpiredBefore(clock.instant().minus(retention));
        if (deleted > 0) {
            log.info("끝난 인가 기록 {}건 삭제 (보존 {})", deleted, retention);
        }
        return deleted;
    }
}
