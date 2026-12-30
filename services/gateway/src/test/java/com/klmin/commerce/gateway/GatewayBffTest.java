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
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.CookieManager;
import java.net.CookiePolicy;
import java.net.HttpCookie;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.URLDecoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Collectors;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.redis.core.ReactiveStringRedisTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.web.util.UriComponentsBuilder;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

/**
 * Gateway 를 BFF 로 띄워 로그인부터 API 릴레이·갱신·로그아웃까지 확인한다 (후속 5-2, ADR 0017).
 * 뒤의 서비스와 SAS(인가 서버)는 JDK HttpServer 하나가 흉내 낸다: {@code /oauth2/token} 은 테스트 키로 서명한 토큰을 주고,
 * 나머지 경로는 받은 경로·Authorization 을 기록한다. 브라우저는 쿠키를 들고 다니는 HttpClient(리다이렉트는 따라가지 않음).
 * 화면 주소는 로컬 개발 기본값({@code localhost:5173}, 관리자 {@code localhost:5174})이라 요청에 그 Host 를 붙인다
 * (Vite 프록시가 원래 Host 를 넘기는 것과 같다).
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Testcontainers(disabledWithoutDocker = true)
class GatewayBffTest {

    @Container
    static final GenericContainer<?> REDIS =
            new GenericContainer<>(DockerImageName.parse("redis:8.4-alpine")).withExposedPorts(6379);

    private static final RSAKey KEY = rsaKey();
    private static final AtomicReference<String> ISSUER_HOLDER = new AtomicReference<>();
    private static final String USER_ID = "01900000-0000-7000-8001-000000000008";
    private static final AtomicReference<String> NONCE = new AtomicReference<>();
    private static final AtomicReference<String> AUDIENCE = new AtomicReference<>("gateway-web");
    private static final AtomicReference<Long> ACCESS_TTL = new AtomicReference<>(600L);
    private static final AtomicReference<List<String>> ROLES = new AtomicReference<>(List.of("USER"));
    private static final java.util.concurrent.atomic.AtomicBoolean REFRESH_REFUSED =
            new java.util.concurrent.atomic.AtomicBoolean();
    /** 인증 서버가 잠시 답하지 못함 (auth-service 가 Redis 를 다시 잡는 중이면 503 Problem Details, ADR 0036) */
    private static final java.util.concurrent.atomic.AtomicBoolean REFRESH_UNAVAILABLE =
            new java.util.concurrent.atomic.AtomicBoolean();

    private static final List<String> TOKEN_REQUESTS = new CopyOnWriteArrayList<>();
    private static final AtomicReference<String> CURRENT_REFRESH = new AtomicReference<>();
    private static final java.util.concurrent.atomic.AtomicInteger REFRESH_SEQ =
            new java.util.concurrent.atomic.AtomicInteger();
    private static final java.util.concurrent.atomic.AtomicInteger STALE_REFRESH_USED =
            new java.util.concurrent.atomic.AtomicInteger();
    private static final AtomicReference<Long> REFRESH_DELAY_MS = new AtomicReference<>(0L);
    private static final AtomicReference<String> LAST_API = new AtomicReference<>();
    /** 가짜 SAS 가 ID token 에 넣는 SSO 세션 식별자 (Back-Channel Logout, ADR 0034) */
    private static final AtomicReference<String> SID = new AtomicReference<>("sid-1");

    /** SAS /userinfo 의 답. null 이면 503 */
    private static final AtomicReference<String> USER_INFO = new AtomicReference<>();

    private static final AtomicReference<Long> USER_INFO_DELAY_MS = new AtomicReference<>(0L);

    private static final HttpServer SAS = fakeAuthorizationServerAndServices();
    private static final String ISSUER = "http://localhost:" + SAS.getAddress().getPort();

    @Value("${local.server.port}")
    int port;

    @Autowired
    ReactiveStringRedisTemplate redis;

    private HttpClient browser;
    private CookieManager cookies;

    private static final java.nio.file.Path CLIENT_KEY_FILE = tempKeyFile();

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        for (String service :
                List.of("AUTH", "ORDER", "INVENTORY", "POINT", "PAYMENT", "NOTIFICATION", "PRODUCT", "SEARCH")) {
            registry.add(service + "_SERVICE_URL", () -> ISSUER);
        }
        registry.add("AUTH_ISSUER", () -> ISSUER);
        registry.add("AUTH_INTERNAL_URL", () -> ISSUER);
        // 클라이언트 인증 키는 임시 디렉터리에 만든다 (홈의 로컬 개발용 파일을 건드리지 않게, ADR 0033)
        registry.add("gateway.bff.client-key.dev-key-file", () -> CLIENT_KEY_FILE.toString());
        registry.add("gateway.bff.cookie-secure", () -> "false");
        registry.add("spring.data.redis.host", REDIS::getHost);
        registry.add("spring.data.redis.port", () -> REDIS.getMappedPort(6379));
    }

    @AfterAll
    static void stop() {
        SAS.stop(0);
    }

    @BeforeEach
    void newBrowser() {
        cookies = new CookieManager(null, CookiePolicy.ACCEPT_ALL);
        browser = HttpClient.newBuilder()
                .cookieHandler(cookies)
                .followRedirects(HttpClient.Redirect.NEVER)
                .build();
        ACCESS_TTL.set(600L);
        AUDIENCE.set("gateway-web");
        ROLES.set(List.of("USER"));
        REFRESH_REFUSED.set(false);
        REFRESH_UNAVAILABLE.set(false);
        TOKEN_REQUESTS.clear();
        REFRESH_SEQ.set(0);
        STALE_REFRESH_USED.set(0);
        REFRESH_DELAY_MS.set(0L);
        LAST_API.set(null);
        SID.set("sid-1");
        USER_INFO.set("{\"sub\":\"" + USER_ID + "\"}");
        USER_INFO_DELAY_MS.set(0L);
    }

    @Test
    void 세션이_없으면_API_는_리다이렉트가_아니라_401() throws Exception {
        HttpResponse<String> response = get("/api/orders/abc", "localhost:5173");
        assertThat(response.statusCode()).isEqualTo(401);
        assertThat(response.headers().firstValue("Location")).isEmpty();
        assertThat(LAST_API.get()).isNull();
    }

    @Test
    void 로그인_시작은_호스트로_클라이언트를_고르고_PKCE_를_붙인다() throws Exception {
        Map<String, String> web = query(location(get("/oauth2/authorization/auto", "localhost:5173")));
        assertThat(web)
                .containsEntry("client_id", "gateway-web")
                .containsEntry("redirect_uri", "http://localhost:5173/login/oauth2/code/gateway-web")
                .containsEntry("code_challenge_method", "S256")
                .containsKeys("state", "nonce", "code_challenge");

        Map<String, String> admin = query(location(get("/oauth2/authorization/auto", "localhost:5174")));
        assertThat(admin)
                .containsEntry("client_id", "gateway-admin")
                .containsEntry("redirect_uri", "http://localhost:5174/login/oauth2/code/gateway-admin");
    }

    @Test
    void 로그인하면_return_to_로_돌아오고_세션으로_부른_API_에_Bearer_가_붙는다() throws Exception {
        String home = login("/orders/1?tab=saga", "localhost:5173");
        assertThat(home).isEqualTo("/orders/1?tab=saga");
        assertThat(cookie("GW_SESSION")).isNotNull();
        assertThat(cookie("GW_SESSION").isHttpOnly()).isTrue();
        assertThat(TOKEN_REQUESTS)
                .anyMatch(r -> r.contains("grant_type=authorization_code") && r.contains("code_verifier="));

        HttpResponse<String> api = get("/api/orders/abc", "localhost:5173");
        assertThat(api.statusCode()).isEqualTo(200);
        assertThat(LAST_API.get()).contains("path=/orders/abc", "auth=Bearer ey", "cookie=null");
    }

    @Test
    void api_me_는_세션의_사용자와_역할을_Gateway_가_답하고_없으면_401() throws Exception {
        assertThat(get("/api/me", "localhost:5173").statusCode()).isEqualTo(401);

        ROLES.set(List.of("USER", "ADMIN"));
        login("/", "localhost:5173");
        HttpResponse<String> me = get("/api/me", "localhost:5173");
        assertThat(me.statusCode()).isEqualTo(200);
        // 로그인 기기·내 계정 화면 주소 = SAS 공개 주소 + /sessions/login·/account/login, 쇼핑몰 = 사용자 화면의 로그인 시작 주소
        assertThat(me.body())
                .isEqualTo("{\"userId\":\"" + USER_ID
                        + "\",\"loginId\":\"klmin\",\"nickname\":\"느긋한고래4821\",\"roles\":[\"ADMIN\",\"USER\"],\"devicesUrl\":\""
                        + ISSUER + "/sessions/login\",\"accountUrl\":\"" + ISSUER
                        + "/account/login\",\"shopUrl\":\"http://localhost:5173/oauth2/authorization/auto\"}");
        // 서비스로 넘기지 않는다
        assertThat(LAST_API.get()).isNull();
    }

    @Test
    void api_me_의_닉네임은_로그인_뒤_바꾼_이름이고_SAS_가_답하지_못하면_로그인_때의_이름() throws Exception {
        login("/", "localhost:5173");
        USER_INFO.set("{\"sub\":\"" + USER_ID + "\",\"nickname\":\"새이름\"}");
        assertThat(get("/api/me", "localhost:5173").body()).contains("\"nickname\":\"새이름\"");

        USER_INFO_DELAY_MS.set(5_000L);
        long started = System.nanoTime();
        assertThat(get("/api/me", "localhost:5173").body()).contains("\"nickname\":\"느긋한고래4821\"");
        assertThat(java.time.Duration.ofNanos(System.nanoTime() - started)).isLessThan(java.time.Duration.ofSeconds(4));

        USER_INFO_DELAY_MS.set(0L);
        USER_INFO.set(null);
        HttpResponse<String> me = get("/api/me", "localhost:5173");
        assertThat(me.statusCode()).isEqualTo(200);
        assertThat(me.body()).contains("\"nickname\":\"느긋한고래4821\"");
    }

    @Test
    void api_me_도_토큰이_끝나가면_갱신하고_인증_서버가_잠시_멈추면_세션의_이름으로_답하고_로그인이_끝났으면_401() throws Exception {
        USER_INFO.set("{\"sub\":\"" + USER_ID + "\",\"nickname\":\"새이름\"}");
        ACCESS_TTL.set(30L);
        login("/", "localhost:5173");
        REFRESH_UNAVAILABLE.set(true);
        HttpResponse<String> unavailable = get("/api/me", "localhost:5173");
        assertThat(unavailable.statusCode()).isEqualTo(200);
        assertThat(unavailable.body()).contains("\"nickname\":\"느긋한고래4821\"");

        REFRESH_UNAVAILABLE.set(false);
        assertThat(get("/api/me", "localhost:5173").body()).contains("\"nickname\":\"새이름\"");
        assertThat(TOKEN_REQUESTS).anyMatch(r -> r.contains("grant_type=refresh_token"));

        REFRESH_REFUSED.set(true);
        assertThat(get("/api/me", "localhost:5173").statusCode()).isEqualTo(401);
    }

    @Test
    void 토큰_갱신이_늦으면_api_me_는_세션의_이름으로_먼저_답하고_갱신은_끝까지_가서_저장된다() throws Exception {
        USER_INFO.set("{\"sub\":\"" + USER_ID + "\",\"nickname\":\"새이름\"}");
        ACCESS_TTL.set(30L);
        login("/", "localhost:5173");
        ACCESS_TTL.set(600L);
        REFRESH_DELAY_MS.set(5_000L);

        long started = System.nanoTime();
        HttpResponse<String> me = get("/api/me", "localhost:5173");
        assertThat(java.time.Duration.ofNanos(System.nanoTime() - started)).isLessThan(java.time.Duration.ofSeconds(4));
        assertThat(me.statusCode()).isEqualTo(200);
        assertThat(me.body()).contains("\"nickname\":\"느긋한고래4821\"");

        // 끊긴 갱신이 저장한 새 토큰을 쓴다. 옛 refresh token 으로 다시 갱신하지 않는다
        assertThat(get("/api/orders/abc", "localhost:5173").statusCode()).isEqualTo(200);
        assertThat(get("/api/me", "localhost:5173").body()).contains("\"nickname\":\"새이름\"");
        assertThat(STALE_REFRESH_USED.get()).isZero();
        assertThat(TOKEN_REQUESTS.stream().filter(r -> r.contains("grant_type=refresh_token")))
                .hasSize(1);
    }

    @Test
    void 같은_세션으로_API_를_동시에_불러도_세션이_유지된다() throws Exception {
        login("/", "localhost:5173");
        get("/api/orders/abc", "localhost:5173");
        String xsrf = cookie("XSRF-TOKEN").getValue();
        // 화면은 한 번에 API 를 여러 개 부른다 (홈: 내 정보·포인트·상품·재고 여러 개, 주문 버튼 연타)
        List<java.util.concurrent.CompletableFuture<HttpResponse<String>>> calls = new java.util.ArrayList<>();
        for (int i = 0; i < 12; i++) {
            HttpRequest.Builder request = request("/api/orders/c" + i, "localhost:5173");
            calls.add(browser.sendAsync(
                    i % 2 == 0
                            ? request.GET().build()
                            : request.header("X-XSRF-TOKEN", xsrf)
                                    .POST(HttpRequest.BodyPublishers.ofString("{}"))
                                    .build(),
                    HttpResponse.BodyHandlers.ofString()));
        }
        for (var call : calls) {
            HttpResponse<String> response = call.get();
            assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
        }
        assertThat(get("/api/me", "localhost:5173").statusCode()).isEqualTo(200);
    }

    @Test
    void 기다리다_끊은_요청이_있어도_다음_요청은_바로_답한다() throws Exception {
        login("/", "localhost:5173");
        // 화면 이동으로 브라우저가 진행 중인 API 를 끊는다(재고 여러 개)
        List<java.util.concurrent.CompletableFuture<HttpResponse<String>>> aborted = new java.util.ArrayList<>();
        for (int i = 0; i < 6; i++) {
            aborted.add(browser.sendAsync(
                    request("/api/orders/slow-" + i, "localhost:5173")
                            .timeout(java.time.Duration.ofMillis(300))
                            .GET()
                            .build(),
                    HttpResponse.BodyHandlers.ofString()));
        }
        for (var call : aborted) {
            assertThat(call).failsWithin(java.time.Duration.ofSeconds(5));
        }
        long started = System.nanoTime();
        HttpResponse<String> me = browser.send(
                request("/api/me", "localhost:5173")
                        .timeout(java.time.Duration.ofSeconds(5))
                        .GET()
                        .build(),
                HttpResponse.BodyHandlers.ofString());
        HttpResponse<String> api = browser.send(
                request("/api/orders/next", "localhost:5173")
                        .timeout(java.time.Duration.ofSeconds(5))
                        .GET()
                        .build(),
                HttpResponse.BodyHandlers.ofString());
        assertThat(me.statusCode()).isEqualTo(200);
        assertThat(api.statusCode()).isEqualTo(200);
        assertThat(java.time.Duration.ofNanos(System.nanoTime() - started)).isLessThan(java.time.Duration.ofSeconds(3));
    }

    @Test
    void 바깥_주소_return_to_는_버리고_클라이언트의_홈으로() throws Exception {
        assertThat(login("//evil.example/x", "localhost:5173")).isEqualTo("http://localhost:5173/");
        newBrowser();
        assertThat(login("/\\evil.example", "localhost:5173")).isEqualTo("http://localhost:5173/");
        newBrowser();
        AUDIENCE.set("gateway-admin");
        assertThat(login(null, "localhost:5174")).isEqualTo("http://localhost:5174/");
    }

    @Test
    void 쿠키로_보내는_상태_변경은_XSRF_토큰이_있어야_한다() throws Exception {
        login("/", "localhost:5173");
        get("/api/orders/abc", "localhost:5173");
        String xsrf = cookie("XSRF-TOKEN").getValue();
        assertThat(cookie("XSRF-TOKEN").isHttpOnly()).isFalse();

        assertThat(post("/api/orders", "localhost:5173", null).statusCode()).isEqualTo(403);
        HttpResponse<String> ok = post("/api/orders", "localhost:5173", xsrf);
        assertThat(ok.statusCode()).isEqualTo(200);
        assertThat(LAST_API.get()).contains("path=/orders", "auth=Bearer ey", "cookie=null");
    }

    @Test
    void access_token_이_곧_끝나면_refresh_로_갱신해_붙인다() throws Exception {
        ACCESS_TTL.set(30L); // 기본 허용 오차(60초) 안이라 다음 요청 때 갱신된다
        login("/", "localhost:5173");
        ACCESS_TTL.set(600L);

        get("/api/orders/abc", "localhost:5173");
        assertThat(TOKEN_REQUESTS)
                .anyMatch(r -> r.contains("grant_type=refresh_token") && r.contains("refresh_token=r-1"));
        assertThat(LAST_API.get()).contains("auth=Bearer ey");
    }

    @Test
    void 관리자는_토큰이_갱신된_뒤에도_관리자_API_를_쓸_수_있다() throws Exception {
        ROLES.set(List.of("ADMIN", "USER"));
        AUDIENCE.set("gateway-admin");
        ACCESS_TTL.set(30L);
        login("/", "localhost:5174");
        ACCESS_TTL.set(600L);

        assertThat(get("/api/admin/payment-faults", "localhost:5174").statusCode())
                .isEqualTo(200);
        assertThat(TOKEN_REQUESTS).anyMatch(r -> r.contains("grant_type=refresh_token"));
        // 갱신으로 세션의 로그인 사용자가 다시 만들어진 뒤에도 ROLE_ADMIN 이 남아 있다
        assertThat(get("/api/admin/payment-faults", "localhost:5174").statusCode())
                .isEqualTo(200);
    }

    @Test
    void refresh_가_거절되면_세션을_끝내고_API_는_401() throws Exception {
        ACCESS_TTL.set(30L);
        login("/", "localhost:5173");
        REFRESH_REFUSED.set(true);

        HttpResponse<String> refused = get("/api/orders/abc", "localhost:5173");
        assertThat(refused.statusCode()).isEqualTo(401);
        assertThat(LAST_API.get()).isNull();
        // 세션이 끝나 다음 요청도 401 (다시 로그인할 때까지)
        REFRESH_REFUSED.set(false);
        assertThat(get("/api/orders/abc", "localhost:5173").statusCode()).isEqualTo(401);
    }

    @Test
    void 인증_서버가_잠시_갱신을_받지_못하면_세션을_두고_503_되살아나면_같은_세션으로_이어진다() throws Exception {
        ACCESS_TTL.set(30L);
        login("/", "localhost:5173");
        ACCESS_TTL.set(600L);
        String sessionId = cookie("GW_SESSION").getValue();
        REFRESH_UNAVAILABLE.set(true);

        HttpResponse<String> unavailable = get("/api/orders/abc", "localhost:5173");
        assertThat(unavailable.statusCode()).isEqualTo(503);
        assertThat(unavailable.headers().firstValue("Retry-After")).hasValue("5");
        assertThat(unavailable.body()).contains(SessionStoreUnavailableHandler.PROBLEM_TYPE);
        assertThat(LAST_API.get()).isNull();

        // 세션도 토큰도 그대로라 되살아나면 같은 refresh token 으로 갱신하고 이어진다 (다시 로그인하지 않는다)
        REFRESH_UNAVAILABLE.set(false);
        assertThat(get("/api/orders/abc", "localhost:5173").statusCode()).isEqualTo(200);
        assertThat(LAST_API.get()).contains("auth=Bearer ");
        assertThat(cookie("GW_SESSION").getValue()).isEqualTo(sessionId);
        assertThat(STALE_REFRESH_USED.get()).isZero();
    }

    @Test
    void 토큰이_끝날_때_같은_세션의_API_를_동시에_불러도_갱신은_한_번이고_모두_통과한다() throws Exception {
        ACCESS_TTL.set(30L);
        login("/", "localhost:5173");
        ACCESS_TTL.set(600L);
        REFRESH_DELAY_MS.set(300L);
        String sessionId = cookie("GW_SESSION").getValue();

        // 화면이 한 번에 부르는 API 여럿. refresh token 이 갱신마다 바뀌므로(ADR 0031) 묶지 않으면 늦은 쪽이 옛 토큰으로 거절된다
        List<java.util.concurrent.CompletableFuture<HttpResponse<String>>> calls = new java.util.ArrayList<>();
        for (int i = 0; i < 10; i++) {
            calls.add(browser.sendAsync(
                    request("/api/orders/r" + i, "localhost:5173").GET().build(),
                    HttpResponse.BodyHandlers.ofString()));
        }
        for (var call : calls) {
            HttpResponse<String> response = call.get();
            assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
        }
        assertThat(TOKEN_REQUESTS.stream()
                        .filter(r -> r.contains("grant_type=refresh_token"))
                        .count())
                .isEqualTo(1);
        // 갱신해도 세션 id 는 그대로다(다른 요청이 옛 id 로 새 토큰을 찾는다)
        assertThat(cookie("GW_SESSION").getValue()).isEqualTo(sessionId);
        assertThat(STALE_REFRESH_USED).hasValue(0);
        // 세션에는 새 refresh token 이 남아 다음 갱신도 된다
        ACCESS_TTL.set(30L);
        assertThat(get("/api/orders/after", "localhost:5173").statusCode()).isEqualTo(200);
    }

    @Test
    void 토큰이_곧_끝나는_수명이어도_동시_요청은_한_번_갱신한_토큰을_같이_쓴다() throws Exception {
        // 새 토큰도 수명이 허용 오차(60초)보다 짧아 늘 "곧 끝남": 기다린 요청은 만료가 아니라 토큰이 바뀐 것으로 판단해야 한다
        ACCESS_TTL.set(30L);
        login("/", "localhost:5173");
        REFRESH_DELAY_MS.set(300L);

        List<java.util.concurrent.CompletableFuture<HttpResponse<String>>> calls = new java.util.ArrayList<>();
        for (int i = 0; i < 6; i++) {
            calls.add(browser.sendAsync(
                    request("/api/orders/s" + i, "localhost:5173").GET().build(),
                    HttpResponse.BodyHandlers.ofString()));
        }
        for (var call : calls) {
            HttpResponse<String> response = call.get();
            assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
        }
        assertThat(STALE_REFRESH_USED).hasValue(0);
    }

    @Test
    void 로그아웃은_세션을_지우고_SAS_OIDC_로그아웃으로_보낸다() throws Exception {
        login("/", "localhost:5173");
        get("/api/orders/abc", "localhost:5173");
        String xsrf = cookie("XSRF-TOKEN").getValue();

        HttpResponse<String> logout = browser.send(
                request("/logout", "localhost:5173")
                        .header("Content-Type", "application/x-www-form-urlencoded")
                        .POST(HttpRequest.BodyPublishers.ofString("_csrf=" + xsrf + "&return_to=%2Forders"))
                        .build(),
                HttpResponse.BodyHandlers.ofString());
        assertThat(logout.statusCode()).isEqualTo(302);
        String target = location(logout);
        assertThat(target).startsWith(ISSUER + "/connect/logout?");
        Map<String, String> params = query(target);
        assertThat(params)
                .containsKey("id_token_hint")
                .containsEntry("post_logout_redirect_uri", "http://localhost:5173/");

        assertThat(get("/api/orders/abc", "localhost:5173").statusCode()).isEqualTo(401);
    }

    @Test
    void Bearer_로_온_요청은_세션_없이도_그대로_검증해_넘긴다() throws Exception {
        String token = jwt(
                Map.of("sub", "01900000-0000-7000-8001-000000000042", "roles", List.of("USER")),
                300,
                "gateway-web",
                null);
        HttpResponse<String> response = browser.send(
                request("/api/orders/abc", "localhost:5173")
                        .header("Authorization", "Bearer " + token)
                        .GET()
                        .build(),
                HttpResponse.BodyHandlers.ofString());
        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(LAST_API.get()).contains("auth=Bearer " + token);
    }

    @Test
    void 토큰_요청은_시크릿_대신_Gateway_키로_서명한_client_assertion_으로_인증한다() throws Exception {
        login("/", "localhost:5173");
        String request = TOKEN_REQUESTS.stream()
                .filter(r -> r.contains("grant_type=authorization_code"))
                .findFirst()
                .orElseThrow();
        // 공유 시크릿(Basic)은 보내지 않는다 (ADR 0033)
        assertThat(request)
                .endsWith(" auth=null")
                .contains("client_id=gateway-web")
                .contains("client_assertion_type="
                        + java.net.URLEncoder.encode(
                                "urn:ietf:params:oauth:client-assertion-type:jwt-bearer", StandardCharsets.UTF_8));
        String assertion =
                URLDecoder.decode(request.replaceAll(".*client_assertion=([^& ]+).*", "$1"), StandardCharsets.UTF_8);

        // auth-service 처럼 Gateway 의 /bff/jwks 에서 공개키를 받아 검증한다
        HttpResponse<String> jwks = browser.send(
                HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/bff/jwks"))
                        .GET()
                        .build(),
                HttpResponse.BodyHandlers.ofString());
        assertThat(jwks.statusCode()).isEqualTo(200);
        JWKSet keys = JWKSet.parse(jwks.body());
        assertThat(keys.getKeys()).allSatisfy(k -> assertThat(k.isPrivate()).isFalse());
        SignedJWT jwt = SignedJWT.parse(assertion);
        RSAKey key = (RSAKey) keys.getKeyByKeyId(jwt.getHeader().getKeyID());
        assertThat(jwt.verify(new com.nimbusds.jose.crypto.RSASSAVerifier(key))).isTrue();
        JWTClaimsSet claims = jwt.getJWTClaimsSet();
        assertThat(claims.getIssuer()).isEqualTo("gateway-web");
        assertThat(claims.getSubject()).isEqualTo("gateway-web");
        // SAS 는 자기 issuer(공개 주소) 기준 aud 만 받는다. 내부 토큰 주소가 아니다
        assertThat(claims.getAudience()).containsExactly(ISSUER);
        assertThat(claims.getJWTID()).isNotBlank();
    }

    @Test
    void Back_Channel_로그아웃은_그_SSO_세션으로_로그인한_Gateway_세션만_지운다() throws Exception {
        SID.set("sid-gone");
        login("/", "localhost:5173");
        HttpClient gone = browser;
        newBrowser();
        SID.set("sid-stays");
        login("/", "localhost:5173");
        HttpClient stays = browser;

        HttpResponse<String> response =
                backChannel("gateway-web", logoutToken("gateway-web", "sid-gone", USER_ID, KEY));
        assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
        // auth-service 가 다시 보낸 알림(ADR 0035): 지울 세션이 없어도 200 이라 다시 보내기를 멈춘다
        assertThat(backChannel("gateway-web", logoutToken("gateway-web", "sid-gone", USER_ID, KEY))
                        .statusCode())
                .isEqualTo(200);

        browser = gone;
        assertThat(get("/api/orders/abc", "localhost:5173").statusCode()).isEqualTo(401);
        browser = stays;
        assertThat(get("/api/orders/abc", "localhost:5173").statusCode()).isEqualTo(200);
    }

    @Test
    void sid_없이_sub_만_온_Back_Channel_로그아웃은_그_사용자의_Gateway_세션을_모두_지운다() throws Exception {
        SID.set("sid-a");
        login("/", "localhost:5173");
        HttpClient first = browser;
        newBrowser();
        SID.set("sid-b");
        AUDIENCE.set("gateway-admin");
        login("/", "localhost:5174");
        HttpClient second = browser;

        assertThat(backChannel("gateway-admin", logoutToken("gateway-admin", null, USER_ID, KEY))
                        .statusCode())
                .isEqualTo(200);

        browser = first;
        assertThat(get("/api/orders/abc", "localhost:5173").statusCode()).isEqualTo(401);
        browser = second;
        assertThat(get("/api/orders/abc", "localhost:5174").statusCode()).isEqualTo(401);
    }

    @Test
    void auth_service_가_서명하지_않았거나_로그아웃_이벤트가_아닌_토큰은_거절하고_세션을_남긴다() throws Exception {
        SID.set("sid-kept");
        login("/", "localhost:5173");

        assertThat(backChannel("gateway-web", logoutToken("gateway-web", "sid-kept", USER_ID, rsaKey()))
                        .statusCode())
                .isEqualTo(400);
        // ID token(이벤트 없음)을 logout token 으로 내밀어도 받지 않는다
        String idToken = jwt(Map.of("sub", USER_ID, "sid", "sid-kept"), 300, "gateway-web", null);
        assertThat(backChannel("gateway-web", idToken).statusCode()).isEqualTo(400);
        // 다른 클라이언트에게 보낸 토큰
        assertThat(backChannel("gateway-web", logoutToken("gateway-admin", "sid-kept", USER_ID, KEY))
                        .statusCode())
                .isEqualTo(400);

        assertThat(get("/api/orders/abc", "localhost:5173").statusCode()).isEqualTo(200);
    }

    @Test
    void 기기를_로그아웃하면_그_기기의_Bearer_토큰만_바로_401() throws Exception {
        String sub = "01900000-0000-7000-8001-000000000051";
        String phone = jwt(Map.of("sub", sub, "roles", List.of("USER"), "sid", "sid-phone"), 300, "scripts", null);
        String laptop = jwt(Map.of("sub", sub, "roles", List.of("USER"), "sid", "sid-laptop"), 300, "scripts", null);
        assertThat(bearer(phone).statusCode()).isEqualTo(200);

        // auth-service 는 클라이언트마다 보낸다: 두 번 와도 같다
        assertThat(backChannel("gateway-web", logoutToken("gateway-web", "sid-phone", sub, KEY))
                        .statusCode())
                .isEqualTo(200);
        assertThat(backChannel("gateway-admin", logoutToken("gateway-admin", "sid-phone", sub, KEY))
                        .statusCode())
                .isEqualTo(200);

        HttpResponse<String> refused = bearer(phone);
        assertThat(refused.statusCode()).isEqualTo(401);
        assertThat(refused.headers().firstValue("WWW-Authenticate"))
                .hasValueSatisfying(value -> assertThat(value).contains("invalid_token"));
        LAST_API.set(null);
        assertThat(bearer(phone).statusCode()).isEqualTo(401);
        assertThat(LAST_API.get()).as("거절한 요청은 서비스로 가지 않는다").isNull();
        // 같은 사용자의 다른 기기는 그대로
        assertThat(bearer(laptop).statusCode()).isEqualTo(200);
        // 폐기 표시는 access token 수명(15분)에 만료 허용 오차(60초)를 더해 남긴다: 그 전에 사라지면 exp 뒤 60초 동안 다시 통과한다
        assertThat(redis.getExpire(BearerRevocations.PREFIX + "sid:sid-phone").block())
                .isGreaterThan(Duration.ofMinutes(15))
                .isLessThanOrEqualTo(Duration.ofMinutes(16));
    }

    @Test
    void sid_없이_sub_만_온_로그아웃은_그때까지_나간_그_사용자의_Bearer_토큰을_모두_거절하고_뒤에_받은_토큰은_통과() throws Exception {
        String sub = "01900000-0000-7000-8001-000000000052";
        Date earlier = Date.from(Instant.now().minusSeconds(30));
        String before =
                jwt(Map.of("sub", sub, "roles", List.of("USER"), "sid", "sid-x", "iat", earlier), 300, "scripts", null);
        String noSid = jwt(Map.of("sub", sub, "roles", List.of("USER"), "iat", earlier), 300, "scripts", null);
        String otherUser = jwt(
                Map.of("sub", "01900000-0000-7000-8001-000000000053", "roles", List.of("USER"), "iat", earlier),
                300,
                "scripts",
                null);

        assertThat(backChannel("gateway-web", logoutToken("gateway-web", null, sub, KEY))
                        .statusCode())
                .isEqualTo(200);

        assertThat(bearer(before).statusCode()).isEqualTo(401);
        assertThat(bearer(noSid).statusCode()).isEqualTo(401);
        assertThat(bearer(otherUser).statusCode()).isEqualTo(200);
        // 로그아웃 뒤에 다시 로그인해 받은 토큰 (iat 가 로그아웃보다 뒤)
        String after = jwt(
                Map.of(
                        "sub",
                        sub,
                        "roles",
                        List.of("USER"),
                        "iat",
                        Date.from(Instant.now().plusSeconds(2))),
                300,
                "scripts",
                null);
        assertThat(bearer(after).statusCode()).isEqualTo(200);
    }

    @Test
    void 늦게_닿은_예전_sub_로그아웃은_더_뒤의_로그아웃_시각을_되돌리지_않는다() throws Exception {
        String sub = "01900000-0000-7000-8001-000000000054";
        assertThat(backChannel("gateway-web", logoutToken("gateway-web", null, sub, KEY, Instant.now()))
                        .statusCode())
                .isEqualTo(200);
        assertThat(backChannel(
                                "gateway-web",
                                logoutToken(
                                        "gateway-web",
                                        null,
                                        sub,
                                        KEY,
                                        Instant.now().minusSeconds(60)))
                        .statusCode())
                .isEqualTo(200);

        String between = jwt(
                Map.of(
                        "sub",
                        sub,
                        "roles",
                        List.of("USER"),
                        "iat",
                        Date.from(Instant.now().minusSeconds(30))),
                300,
                "scripts",
                null);
        assertThat(bearer(between).statusCode()).isEqualTo(401);
        assertThat(redis.getExpire(BearerRevocations.PREFIX + "sub:" + sub).block())
                .isGreaterThan(Duration.ofMinutes(15))
                .isLessThanOrEqualTo(Duration.ofMinutes(16));
    }

    // ---- 브라우저 흉내 ----

    private HttpResponse<String> bearer(String token) throws Exception {
        // 시나리오 스크립트·외부 앱처럼 쿠키 없이 토큰만
        return HttpClient.newHttpClient()
                .send(
                        request("/api/orders/abc", "localhost:5173")
                                .header("Authorization", "Bearer " + token)
                                .GET()
                                .build(),
                        HttpResponse.BodyHandlers.ofString());
    }

    private HttpResponse<String> backChannel(String client, String logoutToken) throws Exception {
        // auth-service 가 내부 주소로 보낸다: 쿠키도 CSRF 토큰도 없다
        return HttpClient.newHttpClient()
                .send(
                        HttpRequest.newBuilder(URI.create(
                                        "http://localhost:" + port + "/logout/connect/back-channel/" + client))
                                .header("Content-Type", "application/x-www-form-urlencoded")
                                .POST(HttpRequest.BodyPublishers.ofString(
                                        "logout_token=" + URLEncoderHolder.encode(logoutToken)))
                                .build(),
                        HttpResponse.BodyHandlers.ofString());
    }

    /** auth-service 가 보내는 logout token (OIDC Back-Channel Logout, ADR 0034) */
    private static String logoutToken(String audience, String sid, String subject, RSAKey key) throws Exception {
        return logoutToken(audience, sid, subject, key, Instant.now());
    }

    private static String logoutToken(String audience, String sid, String subject, RSAKey key, Instant issuedAt)
            throws Exception {
        JWTClaimsSet.Builder claims = new JWTClaimsSet.Builder()
                .issuer(ISSUER)
                .audience(audience)
                .issueTime(Date.from(issuedAt))
                .expirationTime(Date.from(Instant.now().plusSeconds(120)))
                .jwtID(UUID.randomUUID().toString())
                .subject(subject)
                .claim("events", Map.of("http://schemas.openid.net/event/backchannel-logout", Map.of()));
        if (sid != null) {
            claims.claim("sid", sid);
        }
        SignedJWT jwt = new SignedJWT(
                new JWSHeader.Builder(JWSAlgorithm.RS256)
                        .keyID(KEY.getKeyID())
                        .type(new JOSEObjectType("logout+jwt"))
                        .build(),
                claims.build());
        jwt.sign(new RSASSASigner(key));
        return jwt.serialize();
    }

    /** 로그인 시작 → (SAS 는 건너뛰고) 인가 코드 콜백 → 돌아갈 곳 */
    private String login(String returnTo, String host) throws Exception {
        String start = returnTo == null
                ? "/oauth2/authorization/auto"
                : UriComponentsBuilder.fromPath("/oauth2/authorization/auto")
                        .queryParam("return_to", returnTo)
                        .encode()
                        .build()
                        .toUriString();
        Map<String, String> authorize = query(location(get(start, host)));
        NONCE.set(authorize.get("nonce"));
        String callback = URI.create(authorize.get("redirect_uri")).getRawPath() + "?code=c-" + UUID.randomUUID()
                + "&state=" + URLEncoderHolder.encode(authorize.get("state"));
        HttpResponse<String> done = get(callback, host);
        assertThat(done.statusCode()).as("callback " + done.body()).isEqualTo(302);
        return location(done);
    }

    private HttpResponse<String> get(String path, String host) throws Exception {
        return browser.send(request(path, host).GET().build(), HttpResponse.BodyHandlers.ofString());
    }

    private HttpResponse<String> post(String path, String host, String xsrf) throws Exception {
        HttpRequest.Builder builder = request(path, host).header("Content-Type", "application/json");
        if (xsrf != null) {
            builder.header("X-XSRF-TOKEN", xsrf);
        }
        return browser.send(
                builder.POST(HttpRequest.BodyPublishers.ofString("{}")).build(), HttpResponse.BodyHandlers.ofString());
    }

    private HttpRequest.Builder request(String path, String host) {
        return HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                .header("Host", host);
    }

    private HttpCookie cookie(String name) {
        return cookies.getCookieStore().getCookies().stream()
                .filter(c -> c.getName().equals(name))
                .findFirst()
                .orElse(null);
    }

    private static String location(HttpResponse<?> response) {
        return response.headers()
                .firstValue("Location")
                .orElseThrow(() -> new AssertionError("Location 없음: " + response.statusCode()));
    }

    private static Map<String, String> query(String url) {
        return UriComponentsBuilder.fromUriString(url).build().getQueryParams().toSingleValueMap().entrySet().stream()
                .collect(Collectors.toMap(
                        Map.Entry::getKey, e -> URLDecoder.decode(e.getValue(), StandardCharsets.UTF_8)));
    }

    private static final class URLEncoderHolder {
        static String encode(String value) {
            return java.net.URLEncoder.encode(value, StandardCharsets.UTF_8);
        }
    }

    // ---- 가짜 SAS + 서비스 ----

    private static String jwt(Map<String, Object> claims, long ttlSeconds, String audience, String nonce) {
        try {
            Instant now = Instant.now();
            JWTClaimsSet.Builder builder = new JWTClaimsSet.Builder()
                    .issuer(ISSUER_HOLDER.get())
                    .audience(audience)
                    .issueTime(Date.from(now))
                    .expirationTime(Date.from(now.plusSeconds(ttlSeconds)))
                    // SAS 처럼 토큰마다 jti 가 달라 같은 초에 만든 토큰도 값이 다르다
                    .jwtID(UUID.randomUUID().toString());
            claims.forEach(builder::claim);
            if (nonce != null) {
                builder.claim("nonce", nonce);
            }
            SignedJWT jwt = new SignedJWT(
                    new JWSHeader.Builder(JWSAlgorithm.RS256)
                            .keyID(KEY.getKeyID())
                            .type(JOSEObjectType.JWT)
                            .build(),
                    builder.build());
            jwt.sign(new RSASSASigner(KEY));
            return jwt.serialize();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private static HttpServer fakeAuthorizationServerAndServices() {
        try {
            HttpServer server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
            ISSUER_HOLDER.set("http://localhost:" + server.getAddress().getPort());
            server.createContext("/", exchange -> {
                String path = exchange.getRequestURI().getPath();
                if (path.equals("/oauth2/jwks")) {
                    respond(exchange, new JWKSet(KEY.toPublicJWK()).toString());
                } else if (path.equals("/oauth2/token")) {
                    String form = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
                    TOKEN_REQUESTS.add(
                            form + " auth=" + exchange.getRequestHeaders().getFirst("Authorization"));
                    boolean refresh = form.contains("grant_type=refresh_token");
                    if (refresh && REFRESH_UNAVAILABLE.get()) {
                        respond(exchange, 503, """
                                {"type":"urn:commerce-saga:problem:session-store-unavailable","status":503}""");
                        return;
                    }
                    if (refresh && REFRESH_REFUSED.get()) {
                        // SAS 가 refresh 를 거절(만료·SSO 로그아웃으로 기록 삭제)
                        respond(exchange, 400, "{\"error\":\"invalid_grant\"}");
                        return;
                    }
                    // SAS 처럼 refresh token 을 갱신마다 바꾸고(ADR 0031), 이미 바뀐 토큰은 거절한다
                    String nextRefresh;
                    synchronized (CURRENT_REFRESH) {
                        if (refresh) {
                            String presented = URLDecoder.decode(
                                    form.replaceAll(".*refresh_token=([^&]*).*", "$1"), StandardCharsets.UTF_8);
                            if (!presented.equals(CURRENT_REFRESH.get())) {
                                STALE_REFRESH_USED.incrementAndGet();
                                respond(exchange, 400, "{\"error\":\"invalid_grant\"}");
                                return;
                            }
                        }
                        nextRefresh = "r-" + REFRESH_SEQ.incrementAndGet();
                        CURRENT_REFRESH.set(nextRefresh);
                    }
                    if (refresh) {
                        // 갱신이 조금 걸려야 같은 세션의 다른 요청이 그동안 겹친다
                        try {
                            Thread.sleep(REFRESH_DELAY_MS.get());
                        } catch (InterruptedException e) {
                            Thread.currentThread().interrupt();
                        }
                    }
                    String access =
                            jwt(Map.of("sub", USER_ID, "roles", ROLES.get()), ACCESS_TTL.get(), AUDIENCE.get(), null);
                    String id = jwt(
                            Map.of(
                                    "sub",
                                    USER_ID,
                                    "roles",
                                    ROLES.get(),
                                    "auth_time",
                                    Instant.now().getEpochSecond(),
                                    "sid",
                                    SID.get(),
                                    "preferred_username",
                                    "klmin",
                                    "nickname",
                                    "느긋한고래4821"),
                            600,
                            AUDIENCE.get(),
                            refresh ? null : NONCE.get());
                    respond(exchange, """
                            {"access_token":"%s","token_type":"Bearer","expires_in":%d,"scope":"openid",
                             "refresh_token":"%s","id_token":"%s"}
                            """.formatted(access, ACCESS_TTL.get(), nextRefresh, id));
                } else if (path.equals("/userinfo")) {
                    try {
                        Thread.sleep(USER_INFO_DELAY_MS.get());
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                    }
                    String authorization = exchange.getRequestHeaders().getFirst("Authorization");
                    if (USER_INFO.get() == null || authorization == null || !authorization.startsWith("Bearer ey")) {
                        respond(exchange, 503, "{}");
                    } else {
                        respond(exchange, USER_INFO.get());
                    }
                } else {
                    if (path.startsWith("/orders/slow")) {
                        // 느린 서비스: 브라우저가 기다리다 끊는다(화면 이동)
                        try {
                            Thread.sleep(1500);
                        } catch (InterruptedException e) {
                            Thread.currentThread().interrupt();
                        }
                        // 끊긴 뒤 다음 테스트가 도는 중에 끝나므로 LAST_API 에 남기지 않는다
                        respond(exchange, "{}");
                        return;
                    }
                    LAST_API.set("path=" + path
                            + " auth=" + exchange.getRequestHeaders().getFirst("Authorization")
                            + " cookie=" + exchange.getRequestHeaders().getFirst("Cookie"));
                    respond(exchange, "{}");
                }
            });
            // 느린 요청이 다른 요청을 막지 않게
            server.setExecutor(java.util.concurrent.Executors.newCachedThreadPool());
            server.start();
            return server;
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    private static void respond(HttpExchange exchange, String body) throws IOException {
        respond(exchange, 200, body);
    }

    private static void respond(HttpExchange exchange, int status, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().add("Content-Type", "application/json");
        exchange.sendResponseHeaders(status, bytes.length);
        exchange.getResponseBody().write(bytes);
        exchange.close();
    }

    private static RSAKey rsaKey() {
        try {
            return new RSAKeyGenerator(2048).keyID("bff-test-key").generate();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private static java.nio.file.Path tempKeyFile() {
        try {
            return java.nio.file.Files.createTempDirectory("gateway-client-key").resolve("client.pem");
        } catch (IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
    }
}
