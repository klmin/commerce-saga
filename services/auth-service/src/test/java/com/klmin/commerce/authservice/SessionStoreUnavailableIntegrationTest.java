package com.klmin.commerce.authservice;

import static org.assertj.core.api.Assertions.assertThat;

import com.klmin.commerce.authservice.common.web.SessionStoreUnavailable;
import io.lettuce.core.resource.ClientResources;
import io.micrometer.core.instrument.MeterRegistry;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.ServerSocket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.DynamicPropertyRegistrar;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

/**
 * SSO 세션·로그인 실패 횟수를 두는 Redis 가 멈춘 동안 (ADR 0036 결정 2). Postgres 만 띄우고 Redis 주소는 아무도 듣지 않는 포트라
 * 모든 Redis 호출이 연결 실패한다. 로그인·CSRF·기기 API 는 500 이 아니라 503 + Retry-After, 로그인은 통과하지 않는다(fail-closed)
 */
@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
            "auth.cookie.secure=false",
            "outbox.relay.fixed-delay=1h",
            "auth.jwt.dev-key-file=",
            "auth.oauth.backchannel-logout.retry.enabled=false",
            "spring.data.redis.timeout=500ms",
            "spring.data.redis.connect-timeout=500ms"
        })
@Import(SessionStoreUnavailableIntegrationTest.PostgresOnly.class)
@Testcontainers(disabledWithoutDocker = true)
class SessionStoreUnavailableIntegrationTest {

    private static final int REDIS_PORT = closedPort();

    @TestConfiguration(proxyBeanMethods = false)
    static class PostgresOnly {

        @Bean
        @ServiceConnection
        PostgreSQLContainer postgresContainer() {
            return new PostgreSQLContainer(DockerImageName.parse("postgres:18-alpine"));
        }

        @Bean
        DynamicPropertyRegistrar redisDownAndClients() {
            return registry -> {
                registry.add("spring.data.redis.host", () -> "localhost");
                registry.add("spring.data.redis.port", () -> REDIS_PORT);
                registry.add("auth.oauth.clients.gateway-web.jwk-set-url", () -> ClientAssertions.JWK_SET_URL);
                registry.add("auth.oauth.clients.gateway-admin.jwk-set-url", () -> ClientAssertions.JWK_SET_URL);
            };
        }
    }

    @Value("${local.server.port}")
    int port;

    @Autowired
    ClientResources redisClientResources;

    @Test
    void Redis_가_돌아오면_1초_안에_다시_붙는다() {
        // Lettuce 기본값이면 오래 멈춘 뒤 다음 시도까지 최대 30초 (RedisReconnectConfig)
        assertThat(redisClientResources.reconnectDelay().createDelay(16)).isEqualTo(Duration.ofSeconds(1));
    }

    @Autowired
    MeterRegistry meters;

    private final HttpClient client =
            HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER).build();

    @Test
    void CSRF_토큰을_세션에_두지_못하면_503_Problem_Details() throws Exception {
        double before = unavailableCount();

        HttpResponse<String> response = send(HttpRequest.newBuilder(uri("/csrf"))
                .header("Accept", "application/json")
                .GET());

        assertThat(response.statusCode()).isEqualTo(503);
        assertThat(response.headers().firstValue("Retry-After")).hasValue(SessionStoreUnavailable.RETRY_AFTER_SECONDS);
        assertThat(response.headers().firstValue("Content-Type"))
                .hasValueSatisfying(type -> assertThat(type).startsWith("application/problem+json"));
        assertThat(response.body()).contains(SessionStoreUnavailable.PROBLEM_TYPE);
        assertThat(unavailableCount()).isGreaterThan(before);
    }

    @Test
    void ALB_헬스체크_경로는_Redis_가_멈춰도_200() throws Exception {
        // 503 이면 대상이 모두 unhealthy 라 ALB 가 비어 있는 포트로도 보낸다 (ADR 0046)
        assertThat(send(HttpRequest.newBuilder(uri("/actuator/health/readiness"))
                                .GET())
                        .statusCode())
                .isEqualTo(200);
        assertThat(send(HttpRequest.newBuilder(uri("/actuator/health")).GET()).statusCode())
                .isEqualTo(503);
    }

    @Test
    void 로그인_폼_제출은_세션을_읽지_못하면_로그인하지_않고_503_안내_화면() throws Exception {
        HttpResponse<String> response = send(HttpRequest.newBuilder(uri("/login"))
                .header("Cookie", "AUTH_SESSION=c29tZS1zZXNzaW9u")
                .header("Accept", "text/html,application/xhtml+xml,*/*;q=0.8")
                .header("Content-Type", "application/x-www-form-urlencoded")
                .POST(HttpRequest.BodyPublishers.ofString("username=someone&password=not-checked&_csrf=x")));

        assertThat(response.statusCode()).isEqualTo(503);
        assertThat(response.headers().firstValue("Retry-After")).hasValue(SessionStoreUnavailable.RETRY_AFTER_SECONDS);
        assertThat(response.headers().firstValue("Location")).isEmpty();
        assertThat(response.headers().allValues("Set-Cookie")).noneMatch(c -> c.startsWith("AUTH_SESSION="));
        assertThat(response.body()).contains("잠시 후 다시 시도해 주세요");
    }

    @Test
    void 기기_API_도_503() throws Exception {
        HttpResponse<String> response = send(HttpRequest.newBuilder(uri("/sessions"))
                .header("Cookie", "AUTH_SESSION=c29tZS1zZXNzaW9u")
                .header("Accept", "application/json")
                .GET());

        assertThat(response.statusCode()).isEqualTo(503);
        assertThat(response.body()).contains(SessionStoreUnavailable.PROBLEM_TYPE);
    }

    private HttpResponse<String> send(HttpRequest.Builder request) throws Exception {
        return client.send(request.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
    }

    private URI uri(String path) {
        return URI.create("http://localhost:" + port + path);
    }

    private double unavailableCount() {
        var counter = meters.find("auth.session.store.unavailable").counter();
        return counter == null ? 0 : counter.count();
    }

    private static int closedPort() {
        try (ServerSocket socket = new ServerSocket(0)) {
            return socket.getLocalPort();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
