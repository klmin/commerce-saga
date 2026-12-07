package com.klmin.commerce.authservice.auth.adapter.out.redis;

import com.klmin.commerce.authservice.auth.application.port.out.RotatedRefreshTokenPort;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.Optional;

/** 회전으로 바뀐 옛 refresh token {@code auth:rt-rotated:<SHA-256 hex>} → 인가 기록 id, 옛 토큰의 남은 수명만큼 (ADR 0031) */
@Component
class RedisRotatedRefreshTokenAdapter implements RotatedRefreshTokenPort {

    private static final String PREFIX = "auth:rt-rotated:";

    private final StringRedisTemplate redis;

    RedisRotatedRefreshTokenAdapter(StringRedisTemplate redis) {
        this.redis = redis;
    }

    @Override
    public void remember(String tokenHash, String authorizationId, Duration ttl) {
        redis.opsForValue().set(PREFIX + tokenHash, authorizationId, ttl);
    }

    @Override
    public Optional<String> find(String tokenHash) {
        return Optional.ofNullable(redis.opsForValue().get(PREFIX + tokenHash));
    }
}
