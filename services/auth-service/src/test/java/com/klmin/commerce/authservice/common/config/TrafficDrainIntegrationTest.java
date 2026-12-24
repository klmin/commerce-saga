package com.klmin.commerce.authservice.common.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.klmin.commerce.authservice.AuthServiceApplication;
import java.net.ConnectException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Path;
import java.time.Duration;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

/**
 * ALB 가 붙는 앱을 실제로 띄워 종료한다 (ADR 0046). 기다리는 동안 헬스체크는 503(ALB 가 뺀다), 요청은 평소대로 200,
 * 다 기다린 뒤에 포트를 닫는다
 */
@Testcontainers(disabledWithoutDocker = true)
class TrafficDrainIntegrationTest {

    private static final Duration WAIT = Duration.ofSeconds(4);

    @Container
    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer(DockerImageName.parse("postgres:18-alpine"));

    @Container
    static final GenericContainer<?> REDIS =
            new GenericContainer<>(DockerImageName.parse("redis:8.4-alpine")).withExposedPorts(6379);

    @TempDir
    Path keys;

    private final HttpClient http = HttpClient.newHttpClient();

    @Test
    void 종료를_시작하면_헬스체크는_503_요청은_200_이고_기다린_뒤_닫는다() throws Exception {
        var context = start();
        int port = context.getEnvironment().getRequiredProperty("local.server.port", Integer.class);
        assertThat(status(port, "/actuator/health")).isEqualTo(200);
        assertThat(status(port, "/actuator/health/readiness")).isEqualTo(200);

        long start = System.nanoTime();
        var closing = CompletableFuture.runAsync(context::close);
        Thread.sleep(1000);

        assertThat(status(port, "/actuator/health/readiness")).isEqualTo(503);
        assertThat(status(port, "/actuator/health")).isEqualTo(503);
        assertThat(status(port, "/actuator/health/liveness")).isEqualTo(200);
        assertThat(status(port, "/csrf")).isEqualTo(200);
        assertThat(closing).isNotDone();

        closing.get(60, TimeUnit.SECONDS);
        assertThat(Duration.ofNanos(System.nanoTime() - start)).isGreaterThanOrEqualTo(WAIT);
        assertThatThrownBy(() -> status(port, "/csrf")).isInstanceOf(ConnectException.class);
    }

    private ConfigurableApplicationContext start() {
        return new SpringApplicationBuilder(AuthServiceApplication.class)
                .run(
                        "--server.port=0",
                        "--shutdown.drain-wait=" + WAIT.toSeconds() + "s",
                        "--spring.data.redis.host=" + REDIS.getHost(),
                        "--spring.data.redis.port=" + REDIS.getMappedPort(6379),
                        "--spring.datasource.url=" + POSTGRES.getJdbcUrl(),
                        "--spring.datasource.username=" + POSTGRES.getUsername(),
                        "--spring.datasource.password=" + POSTGRES.getPassword(),
                        "--auth.jwt.dev-key-file=" + keys.resolve("jwt.pem"),
                        "--outbox.relay.fixed-delay=1h",
                        "--auth.oauth.backchannel-logout.retry.enabled=false");
    }

    private int status(int port, String path) throws Exception {
        var request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                .timeout(Duration.ofSeconds(3))
                .build();
        return http.send(request, HttpResponse.BodyHandlers.discarding()).statusCode();
    }
}
