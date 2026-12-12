package com.klmin.commerce.gateway;

import com.sun.net.httpserver.HttpServer;
import io.micrometer.core.instrument.MeterRegistry;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Redis(세션 저장소)가 멈춘 동안 (ADR 0036 결정 2). Redis 주소를 아무도 듣지 않는 포트로 두어 모든 Redis 호출이 연결 실패한다.
 * 세션을 읽어야 하는 요청·세션에 써야 하는 로그인 시작은 500·401 이 아니라 503 + Retry-After, 세션 쿠키를 지우지 않는다.
 * 세션 쿠키가 없는 비로그인 조회는 그대로 통과한다(rate limit 은 Redis 오류면 통과)
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class SessionStoreUnavailableTest {

    static {
        // JDK HttpClient 는 이 값을 처음 쓸 때 한 번 읽는다. 같은 JVM 에서 뒤에 도는 GatewayBffTest 가 Host 를 바꿔 보낼 수 있게
        // 이 클래스가 먼저 돌아도 같은 값을 둔다
        System.setProperty("jdk.httpclient.allowRestrictedHeaders", "host");
    }

    private static final int REDIS_PORT = closedPort();
    private static final HttpServer UPSTREAM = upstream();
    private static final String UPSTREAM_URL = "http://localhost:" + UPSTREAM.getAddress().getPort();

    @Value("${local.server.port}")
    int port;

    @Autowired
    MeterRegistry meters;

    private final HttpClient client = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER).build();

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) throws IOException {
        for (String service : List.of("ORDER", "INVENTORY", "POINT", "PAYMENT", "NOTIFICATION", "PRODUCT", "SEARCH", "COUPON")) {
            registry.add(service + "_SERVICE_URL", () -> UPSTREAM_URL);
        }
        registry.add("AUTH_ISSUER", () -> UPSTREAM_URL);
        registry.add("AUTH_INTERNAL_URL", () -> UPSTREAM_URL);
        Path key = Files.createTempDirectory("gw-key").resolve("client.pem");
        registry.add("gateway.bff.client-key.dev-key-file", key::toString);
        registry.add("gateway.bff.cookie-secure", () -> "false");
        registry.add("spring.data.redis.host", () -> "localhost");
        registry.add("spring.data.redis.port", () -> REDIS_PORT);
        registry.add("spring.data.redis.timeout", () -> "500ms");
        registry.add("spring.data.redis.connect-timeout", () -> "500ms");
    }

    @AfterAll
    static void stop() {
        UPSTREAM.stop(0);
    }

    @Test
    void 세션_쿠키가_있는_API_는_503_과_Retry_After_를_주고_쿠키를_지우지_않는다() throws Exception {
        double before = unavailableCount();

        HttpResponse<String> response = send(HttpRequest.newBuilder(uri("/api/orders/abc"))
                .header("Cookie", "GW_SESSION=some-session-id")
                .header("Accept", "application/json"));

        assertThat(response.statusCode()).isEqualTo(503);
        assertThat(response.headers().firstValue("Retry-After")).hasValue("5");
        assertThat(response.headers().firstValue("Content-Type")).hasValueSatisfying(
                type -> assertThat(type).startsWith("application/problem+json"));
        assertThat(response.body()).contains(SessionStoreUnavailableHandler.PROBLEM_TYPE).contains("\"status\":503");
        assertThat(response.headers().allValues("Set-Cookie")).noneMatch(c -> c.startsWith("GW_SESSION="));
        assertThat(unavailableCount()).isEqualTo(before + 1);
    }

    @Test
    void 로그인_시작은_세션에_쓰지_못하면_503_안내_화면() throws Exception {
        HttpResponse<String> response = send(HttpRequest.newBuilder(uri("/oauth2/authorization/auto"))
                .header("Accept", "text/html,application/xhtml+xml,*/*;q=0.8"));

        assertThat(response.statusCode()).isEqualTo(503);
        assertThat(response.headers().firstValue("Retry-After")).hasValue("5");
        assertThat(response.headers().firstValue("Location")).isEmpty();
        assertThat(response.headers().firstValue("Content-Type")).hasValueSatisfying(
                type -> assertThat(type).startsWith("text/html"));
        assertThat(response.body()).contains("잠시 후 다시 시도해 주세요");
    }

    @Test
    void 세션_쿠키가_없는_비로그인_조회는_그대로_통과한다() throws Exception {
        HttpResponse<String> response = send(HttpRequest.newBuilder(uri("/api/products")));

        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.body()).isEqualTo("[]");
    }

    private HttpResponse<String> send(HttpRequest.Builder request) throws Exception {
        return client.send(request.GET().build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
    }

    private URI uri(String path) {
        return URI.create("http://localhost:" + port + path);
    }

    private double unavailableCount() {
        var counter = meters.find("gateway.session.store.unavailable").counter();
        return counter == null ? 0 : counter.count();
    }

    private static int closedPort() {
        try (ServerSocket socket = new ServerSocket(0)) {
            return socket.getLocalPort();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static HttpServer upstream() {
        try {
            HttpServer server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
            server.createContext("/", exchange -> {
                byte[] body = "[]".getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().add("Content-Type", "application/json");
                exchange.sendResponseHeaders(200, body.length);
                exchange.getResponseBody().write(body);
                exchange.close();
            });
            server.start();
            return server;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
