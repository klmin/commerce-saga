package com.klmin.commerce.gateway;

import static org.assertj.core.api.Assertions.assertThat;

import com.nimbusds.jose.JOSEObjectType;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import com.sun.net.httpserver.HttpServer;
import io.lettuce.core.resource.ClientResources;
import io.micrometer.core.instrument.MeterRegistry;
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
import java.time.Duration;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/**
 * Redis(세션 저장소)가 멈춘 동안 (ADR 0036 결정 2). Redis 주소를 아무도 듣지 않는 포트로 두어 모든 Redis 호출이 연결 실패한다.
 * 세션을 읽어야 하는 요청·세션에 써야 하는 로그인 시작은 500·401 이 아니라 503 + Retry-After, 세션 쿠키를 지우지 않는다.
 * 세션 쿠키가 없는 비로그인 조회는 그대로 통과한다(rate limit 은 Redis 오류면 통과)
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class SessionStoreUnavailableTest {

    private static final RSAKey KEY = rsaKey();
    private static final int REDIS_PORT = closedPort();
    private static final HttpServer UPSTREAM = upstream();
    private static final String UPSTREAM_URL =
            "http://localhost:" + UPSTREAM.getAddress().getPort();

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

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) throws IOException {
        for (String service :
                List.of("ORDER", "INVENTORY", "POINT", "PAYMENT", "NOTIFICATION", "PRODUCT", "SEARCH", "COUPON")) {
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
        assertThat(response.headers().firstValue("Content-Type"))
                .hasValueSatisfying(type -> assertThat(type).startsWith("application/problem+json"));
        assertThat(response.body())
                .contains(SessionStoreUnavailableHandler.PROBLEM_TYPE)
                .contains("\"status\":503");
        assertThat(response.headers().allValues("Set-Cookie")).noneMatch(c -> c.startsWith("GW_SESSION="));
        assertThat(unavailableCount()).isEqualTo(before + 1);
    }

    @Test
    void ALB_헬스체크_경로는_Redis_가_멈춰도_200() throws Exception {
        // 503 이면 대상이 모두 unhealthy 라 ALB 가 비어 있는 포트로도 보낸다 (ADR 0046)
        assertThat(send(HttpRequest.newBuilder(uri("/actuator/health/readiness")))
                        .statusCode())
                .isEqualTo(200);
        assertThat(send(HttpRequest.newBuilder(uri("/actuator/health"))).statusCode())
                .isEqualTo(503);
    }

    @Test
    void 로그인_시작은_세션에_쓰지_못하면_503_안내_화면() throws Exception {
        HttpResponse<String> response = send(HttpRequest.newBuilder(uri("/oauth2/authorization/auto"))
                .header("Accept", "text/html,application/xhtml+xml,*/*;q=0.8"));

        assertThat(response.statusCode()).isEqualTo(503);
        assertThat(response.headers().firstValue("Retry-After")).hasValue("5");
        assertThat(response.headers().firstValue("Location")).isEmpty();
        assertThat(response.headers().firstValue("Content-Type"))
                .hasValueSatisfying(type -> assertThat(type).startsWith("text/html"));
        assertThat(response.body()).contains("잠시 후 다시 시도해 주세요");
    }

    @Test
    void 세션_쿠키가_없는_비로그인_조회는_그대로_통과한다() throws Exception {
        HttpResponse<String> response = send(HttpRequest.newBuilder(uri("/api/products")));

        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.body()).isEqualTo("[]");
    }

    @Test
    void Bearer_요청은_폐기_목록을_확인할_수_없으면_통과시키지_않고_503() throws Exception {
        // 서명·만료는 맞는 토큰. Redis 를 읽지 못하면 로그아웃했는지 알 수 없다 (ADR 0038, fail-closed)
        String token = sign(
                new JWTClaimsSet.Builder()
                        .subject("01900000-0000-7000-8001-000000000061")
                        .audience("scripts")
                        .claim("roles", List.of("USER"))
                        .claim("sid", "sid-1"),
                JOSEObjectType.JWT);

        HttpResponse<String> response = send(HttpRequest.newBuilder(uri("/api/orders/abc"))
                .header("Authorization", "Bearer " + token)
                .header("Accept", "application/json"));

        assertThat(response.statusCode()).isEqualTo(503);
        assertThat(response.headers().firstValue("Retry-After")).hasValue("5");
    }

    @Test
    void Back_Channel_로그아웃은_폐기_목록에_남기지_못하면_성공으로_답하지_않는다() throws Exception {
        // 실패로 답해야 auth-service 가 다시 보낸다 (ADR 0035·0038)
        String logoutToken = sign(
                new JWTClaimsSet.Builder()
                        .subject("01900000-0000-7000-8001-000000000061")
                        .audience("gateway-web")
                        .claim("sid", "sid-1")
                        .claim("events", Map.of("http://schemas.openid.net/event/backchannel-logout", Map.of())),
                new JOSEObjectType("logout+jwt"));

        HttpResponse<String> response = client.send(
                HttpRequest.newBuilder(uri("/logout/connect/back-channel/gateway-web"))
                        .header("Content-Type", "application/x-www-form-urlencoded")
                        .POST(HttpRequest.BodyPublishers.ofString("logout_token=" + logoutToken))
                        .build(),
                HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));

        assertThat(response.statusCode()).as(response.body()).isGreaterThanOrEqualTo(500);
    }

    private static String sign(JWTClaimsSet.Builder claims, JOSEObjectType type) throws Exception {
        Instant now = Instant.now();
        claims.issuer(UPSTREAM_URL)
                .issueTime(Date.from(now))
                .expirationTime(Date.from(now.plusSeconds(120)))
                .jwtID(UUID.randomUUID().toString());
        SignedJWT jwt = new SignedJWT(
                new JWSHeader.Builder(JWSAlgorithm.RS256)
                        .keyID(KEY.getKeyID())
                        .type(type)
                        .build(),
                claims.build());
        jwt.sign(new RSASSASigner(KEY));
        return jwt.serialize();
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

    private static RSAKey rsaKey() {
        try {
            return new RSAKeyGenerator(2048).keyID("test").generate();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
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
                // auth-service JWKS (Bearer·logout token 서명 확인). 그 밖은 빈 목록을 주는 서비스
                String path = exchange.getRequestURI().getPath();
                byte[] body = (path.equals("/oauth2/jwks") ? new JWKSet(KEY.toPublicJWK()).toString() : "[]")
                        .getBytes(StandardCharsets.UTF_8);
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
