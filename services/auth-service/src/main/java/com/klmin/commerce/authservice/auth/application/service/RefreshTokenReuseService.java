package com.klmin.commerce.authservice.auth.application.service;

import com.klmin.commerce.authservice.auth.application.port.in.RefreshTokenReuseUseCase;
import com.klmin.commerce.authservice.auth.application.port.out.RotatedRefreshTokenPort;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;
import java.util.Optional;

/**
 * refresh token 재사용 감지 (ADR 0031). 옛 토큰은 SHA-256 해시로만 둔다(저장소가 새도 토큰을 되살릴 수 없게).
 * 기억하는 기간은 옛 토큰이 원래 끝나는 때까지: 그 뒤에 오면 어차피 만료라 재사용인지 따질 필요가 없다
 */
@Service
public class RefreshTokenReuseService implements RefreshTokenReuseUseCase {

    private static final Logger log = LoggerFactory.getLogger(RefreshTokenReuseService.class);

    private final RotatedRefreshTokenPort rotatedTokens;
    private final Clock clock;
    private final Counter reused;

    public RefreshTokenReuseService(RotatedRefreshTokenPort rotatedTokens, Clock clock, MeterRegistry meters) {
        this.rotatedTokens = rotatedTokens;
        this.clock = clock;
        this.reused = Counter.builder("auth.refresh.token.reuse")
                .description("회전으로 이미 바뀐 refresh token 이 다시 와 그 인가 기록을 끊은 횟수 (ADR 0031)")
                .register(meters);
    }

    @Override
    public void rotated(String authorizationId, String previousToken, Instant previousExpiresAt) {
        if (previousExpiresAt == null) {
            return;
        }
        Duration ttl = Duration.between(clock.instant(), previousExpiresAt);
        if (ttl.isNegative() || ttl.isZero()) {
            return;
        }
        rotatedTokens.remember(hash(previousToken), authorizationId, ttl);
    }

    @Override
    public Optional<String> detectReuse(String token) {
        Optional<String> authorizationId = rotatedTokens.find(hash(token));
        authorizationId.ifPresent(id -> {
            reused.increment();
            log.warn("이미 바뀐 refresh token 이 다시 왔다(탈취 의심): 인가 기록 {} 의 토큰을 모두 끊는다", id);
        });
        return authorizationId;
    }

    static String hash(String token) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(token.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
