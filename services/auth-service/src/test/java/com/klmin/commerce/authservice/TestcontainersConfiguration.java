package com.klmin.commerce.authservice;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.springframework.test.context.DynamicPropertyRegistrar;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

@TestConfiguration(proxyBeanMethods = false)
public class TestcontainersConfiguration {

    @Bean
    @ServiceConnection
    PostgreSQLContainer postgresContainer() {
        return new PostgreSQLContainer(DockerImageName.parse("postgres:18-alpine"));
    }

    @Bean
    @ServiceConnection(name = "redis")
    GenericContainer<?> redisContainer() {
        return new GenericContainer<>(DockerImageName.parse("redis:8.4-alpine")).withExposedPorts(6379);
    }

    /** 클라이언트의 공개키 주소 = 테스트용 JWKS 서버 (private_key_jwt, ADR 0033) */
    @Bean
    DynamicPropertyRegistrar gatewayClientJwks() {
        return registry -> {
            registry.add("auth.oauth.clients.gateway-web.jwk-set-url", () -> ClientAssertions.JWK_SET_URL);
            registry.add("auth.oauth.clients.gateway-admin.jwk-set-url", () -> ClientAssertions.JWK_SET_URL);
            registry.add(
                    "auth.oauth.clients.gateway-web.backchannel-logout-uri",
                    () -> ClientAssertions.backChannelLogoutUri("gateway-web"));
            registry.add(
                    "auth.oauth.clients.gateway-admin.backchannel-logout-uri",
                    () -> ClientAssertions.backChannelLogoutUri("gateway-admin"));
            // 이 계정을 함께 쓰는 다른 서비스 (ADR 0070)
            registry.add("auth.oauth.clients.chartline.enabled", () -> true);
            registry.add("auth.oauth.clients.chartline.jwk-set-url", () -> ClientAssertions.JWK_SET_URL);
            registry.add(
                    "auth.oauth.clients.chartline.backchannel-logout-uri",
                    () -> ClientAssertions.backChannelLogoutUri("chartline"));
        };
    }
}
