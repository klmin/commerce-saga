package com.klmin.commerce.authservice.auth.application.port.out;

import java.time.Duration;
import java.util.Optional;

/** 회전으로 바뀐 옛 refresh token(해시) → 인가 기록 id. 옛 토큰의 남은 수명 동안만 둔다 (ADR 0031) */
public interface RotatedRefreshTokenPort {

    void remember(String tokenHash, String authorizationId, Duration ttl);

    Optional<String> find(String tokenHash);
}
