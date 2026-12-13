package com.klmin.commerce.authservice.common.config;

import io.lettuce.core.resource.ClientResources;
import io.lettuce.core.resource.DefaultClientResources;
import org.junit.jupiter.api.Test;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;

class RedisReconnectConfigTest {

    @Test
    void 다시_붙는_대기는_상한을_넘지_않는다() {
        DefaultClientResources.Builder builder = DefaultClientResources.builder();
        new RedisReconnectConfig().redisReconnectDelay(Duration.ofSeconds(1)).customize(builder);
        ClientResources resources = builder.build();
        try {
            // 기본값이면 16번째 시도 앞에서 30초를 기다린다
            assertThat(resources.reconnectDelay().createDelay(1)).isLessThanOrEqualTo(Duration.ofMillis(1));
            assertThat(resources.reconnectDelay().createDelay(16)).isEqualTo(Duration.ofSeconds(1));
            assertThat(resources.reconnectDelay().createDelay(100)).isEqualTo(Duration.ofSeconds(1));
        } finally {
            resources.shutdown();
        }
    }
}
