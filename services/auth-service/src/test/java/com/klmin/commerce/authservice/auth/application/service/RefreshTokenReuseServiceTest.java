package com.klmin.commerce.authservice.auth.application.service;

import com.klmin.commerce.authservice.auth.application.port.out.RotatedRefreshTokenPort;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

class RefreshTokenReuseServiceTest {

    static final Instant NOW = Instant.parse("2026-12-08T00:00:00Z");

    final Map<String, String> store = new HashMap<>();
    final Map<String, Duration> ttls = new HashMap<>();
    final SimpleMeterRegistry meters = new SimpleMeterRegistry();
    RefreshTokenReuseService service;

    @BeforeEach
    void setUp() {
        RotatedRefreshTokenPort port = new RotatedRefreshTokenPort() {
            @Override
            public void remember(String tokenHash, String authorizationId, Duration ttl) {
                store.put(tokenHash, authorizationId);
                ttls.put(tokenHash, ttl);
            }

            @Override
            public Optional<String> find(String tokenHash) {
                return Optional.ofNullable(store.get(tokenHash));
            }
        };
        service = new RefreshTokenReuseService(port, Clock.fixed(NOW, ZoneOffset.UTC), meters);
    }

    @Test
    void 옛_토큰은_원문이_아니라_해시로_남은_수명만큼_기억한다() {
        service.rotated("a-1", "rt-1", NOW.plusSeconds(3600));

        assertThat(store).doesNotContainKey("rt-1").containsValue("a-1");
        String key = store.keySet().iterator().next();
        assertThat(key).hasSize(64).isEqualTo(RefreshTokenReuseService.hash("rt-1"));
        assertThat(ttls.get(key)).isEqualTo(Duration.ofHours(1));
    }

    @Test
    void 이미_끝났거나_만료가_없는_옛_토큰은_기억하지_않는다() {
        service.rotated("a-1", "rt-1", NOW);
        service.rotated("a-1", "rt-2", NOW.minusSeconds(1));
        service.rotated("a-1", "rt-3", null);

        assertThat(store).isEmpty();
    }

    @Test
    void 기억한_옛_토큰이_오면_인가_기록_id_를_주고_재사용을_센다() {
        service.rotated("a-1", "rt-1", NOW.plusSeconds(3600));

        assertThat(service.detectReuse("rt-1")).contains("a-1");
        assertThat(service.detectReuse("rt-2")).isEmpty();
        assertThat(meters.counter("auth.refresh.token.reuse").count()).isEqualTo(1.0);
    }
}
