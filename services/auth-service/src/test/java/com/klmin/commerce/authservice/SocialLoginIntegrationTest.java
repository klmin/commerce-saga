package com.klmin.commerce.authservice;

import com.klmin.commerce.authservice.auth.application.port.in.ManageDevicesUseCase;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.DynamicPropertyRegistrar;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.web.util.UriComponentsBuilder;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/** 가짜 OIDC 서버(mock-oauth2-server)를 구글 자리에 두고 소셜 로그인 전체를 돈다 (ADR 0044) */
@SpringBootTest(properties = {"auth.cookie.secure=false", "outbox.relay.fixed-delay=1h", "auth.jwt.dev-key-file=",
        "auth.oauth.backchannel-logout.retry.enabled=false", "auth.email-verification.max-sends-per-client=1000"})
@AutoConfigureMockMvc
@Import({TestcontainersConfiguration.class, EmailVerificationIntegrationTest.MailpitConfiguration.class,
        SocialLoginIntegrationTest.MockOidcConfiguration.class})
@Testcontainers(disabledWithoutDocker = true)
class SocialLoginIntegrationTest {

    @TestConfiguration(proxyBeanMethods = false)
    static class MockOidcConfiguration {

        @Bean
        GenericContainer<?> mockOidc() {
            return new GenericContainer<>(DockerImageName.parse("ghcr.io/navikt/mock-oauth2-server:8.1.0"))
                    .withEnv("JSON_CONFIG", "{\"interactiveLogin\":true}")
                    .withExposedPorts(8080).waitingFor(Wait.forHttp("/isalive").forPort(8080));
        }

        @Bean
        DynamicPropertyRegistrar mockOidcAddress(@Qualifier("mockOidc") GenericContainer<?> mockOidc) {
            return registry -> {
                String google = "auth.social.providers.google.";
                registry.add(google + "client-id", () -> "test-client");
                registry.add(google + "client-secret", () -> "test-secret");
                registry.add(google + "issuer", () -> issuer(mockOidc));
                registry.add(google + "authorization-uri", () -> issuer(mockOidc) + "/authorize");
                registry.add(google + "token-uri", () -> issuer(mockOidc) + "/token");
                registry.add(google + "jwk-set-uri", () -> issuer(mockOidc) + "/jwks");
            };
        }

        private static String issuer(GenericContainer<?> server) {
            return "http://" + server.getHost() + ":" + server.getMappedPort(8080) + "/google";
        }
    }

    @Autowired
    MockMvc mvc;

    @Autowired
    @Qualifier("mailpit")
    GenericContainer<?> mailpit;

    @Autowired
    JdbcClient jdbc;

    @Autowired
    ManageDevicesUseCase devices;

    private final JsonMapper json = JsonMapper.builder().build();
    private final String subject = UUID.randomUUID().toString();
    private final String email = "s" + subject.substring(0, 8) + "@example.com";

    @Test
    void 첫_로그인은_이메일_코드와_닉네임으로_가입하고_다음부터는_바로_로그인된다() throws Exception {
        Browser browser = new Browser();
        browser.openAuthorize(); // 앱에서 시작한 로그인
        assertThat(browser.google(subject, email)).endsWith("/social-signup");

        // 아직 우리 회원이 아니다. subject 가 userId 와 같은 모양(UUID)이어도 로그인한 것이 되지 않는다
        assertThat(browser.perform(get("/sessions").accept(MediaType.APPLICATION_JSON)).getResponse().getStatus()).isEqualTo(401);
        JsonNode pending = body(browser.perform(get("/social/signup")));
        assertThat(pending.get("provider").asString()).isEqualTo("google");
        assertThat(pending.get("email").asString()).isEqualTo(email);
        assertThat(pending.get("verified").asBoolean()).isFalse();
        assertThat(pending.get("nickname").asString()).matches("[가-힣]+ [가-힣]+ [0-9]{4}");

        // 이메일을 인증하기 전에는 가입할 수 없다
        assertThat(browser.post("/social/signup", Map.of("nickname", "푸른 고래")).getResponse().getStatus()).isEqualTo(409);
        JsonNode verified = browser.verifyEmail(email);
        assertThat(verified.get("verified").asBoolean()).isTrue();
        assertThat(verified.get("registered").asBoolean()).isFalse();
        assertThat(browser.post("/social/signup", Map.of("nickname", "관리자")).getResponse().getStatus()).isEqualTo(400);

        MvcResult joined = browser.post("/social/signup", Map.of("nickname", "푸른  고래"));
        assertThat(joined.getResponse().getStatus()).isEqualTo(200);
        assertThat(body(joined).get("redirectTo").asString()).startsWith("/oauth2/authorize?");
        assertThat(browser.perform(get("/sessions").accept(MediaType.APPLICATION_JSON)).getResponse().getStatus()).isEqualTo(200);
        assertThat(browser.perform(get("/social/signup")).getResponse().getStatus()).isEqualTo(404);

        UUID userId = userIdOf(subject);
        assertThat(jdbc.sql("""
                select count(*) from users where id = ? and login_id is null and password_hash is null
                and email = ? and email_verified_at is not null and nickname = '푸른 고래'""")
                .params(userId, email).query(Long.class).single()).isEqualTo(1);
        assertThat(jdbc.sql("select count(*) from outbox where aggregateid = ?").param(userId.toString())
                .query(Long.class).single()).isEqualTo(1);
        // 저장된 인가 요청으로 돌아가면 인가 코드가 나온다
        MvcResult code = browser.perform(get(URI.create(body(joined).get("redirectTo").asString())).accept(MediaType.TEXT_HTML));
        assertThat(location(code)).startsWith("http://127.0.0.1/scripts/callback?code=");

        Browser another = new Browser();
        another.openAuthorize();
        assertThat(another.google(subject, "changed@example.com")).contains("/oauth2/authorize?");
        assertThat(another.perform(get("/sessions").accept(MediaType.APPLICATION_JSON)).getResponse().getStatus()).isEqualTo(200);
    }

    @Test
    void 이메일이_기존_회원과_같으면_코드를_맞힌_뒤에_알리고_연결하면_그_회원으로_로그인된다() throws Exception {
        String loginId = "g" + subject.substring(0, 8);
        UUID member = UUID.randomUUID();
        jdbc.sql("""
                insert into users (id, login_id, password_hash, status, email, email_verified_at, created_at, updated_at)
                values (?, ?, 'hash', 'ACTIVE', ?, now(), now(), now())""").params(member, loginId, email).update();
        jdbc.sql("insert into user_roles (user_id, role) values (?, 'USER')").param(member).update();

        Browser browser = new Browser();
        browser.google(subject, email);
        assertThat(body(browser.perform(get("/social/signup"))).get("registered").asBoolean()).isFalse();
        assertThat(browser.post("/social/signup/link", Map.of()).getResponse().getStatus()).isEqualTo(409);

        assertThat(browser.verifyEmail(email).get("registered").asBoolean()).isTrue();
        assertThat(browser.post("/social/signup", Map.of("nickname", "푸른 고래")).getResponse().getStatus()).isEqualTo(409);
        assertThat(browser.post("/social/signup/link", Map.of()).getResponse().getStatus()).isEqualTo(200);

        assertThat(userIdOf(subject)).isEqualTo(member);
        assertThat(browser.perform(get("/sessions").accept(MediaType.APPLICATION_JSON)).getResponse().getStatus()).isEqualTo(200);
    }

    @Test
    void 다른_이메일로_코드를_보내면_앞서_인증한_이메일로는_가입할_수_없다() throws Exception {
        Browser browser = new Browser();
        browser.google(subject, email);
        assertThat(browser.verifyEmail(email).get("verified").asBoolean()).isTrue();

        assertThat(browser.post("/social/signup/codes", Map.of("email", " Other-" + email + " ")).getResponse().getStatus()).isEqualTo(202);
        JsonNode pending = body(browser.perform(get("/social/signup")));
        assertThat(pending.get("verified").asBoolean()).isFalse();
        assertThat(pending.get("email").asString()).isEqualTo("other-" + email);
        assertThat(browser.post("/social/signup", Map.of("nickname", "푸른 고래")).getResponse().getStatus()).isEqualTo(409);
    }

    @Test
    void 이미_로그인한_브라우저에서_모르는_소셜_계정이_와도_로그인과_기기_기록은_그대로다() throws Exception {
        Browser browser = new Browser();
        browser.google(subject, email);
        browser.verifyEmail(email);
        assertThat(browser.post("/social/signup", Map.of("nickname", "푸른 고래")).getResponse().getStatus()).isEqualTo(200);
        Cookie signedIn = browser.session;

        assertThat(browser.google("unknown-" + subject, "unknown-" + email)).endsWith("/login");
        assertThat(browser.perform(get("/social/signup")).getResponse().getStatus()).isEqualTo(404);
        assertThat(browser.session.getValue()).isEqualTo(signedIn.getValue());

        // 비밀번호 재설정이 쓰는 모든 기기 로그아웃이 이 세션에도 닿는다
        devices.logoutOthers(userIdOf(subject), null);
        assertThat(browser.perform(get("/sessions").accept(MediaType.APPLICATION_JSON)).getResponse().getStatus()).isEqualTo(401);
    }

    @Test
    void 다른_브라우저가_받은_코드나_위조한_state_로는_로그인되지_않는다() throws Exception {
        Browser attacker = new Browser();
        String callback = attacker.callback(subject, email);

        Browser victim = new Browser();
        victim.csrf();
        assertThat(location(victim.perform(get(URI.create(callback))))).endsWith("/signin?error=social");
        assertThat(victim.perform(get("/social/signup")).getResponse().getStatus()).isEqualTo(404);
    }

    @Test
    void 회사_화면에서_취소하면_로그인_화면으로_돌아온다() throws Exception {
        Browser browser = new Browser();
        String state = UriComponentsBuilder.fromUriString(browser.startGoogle()).build().getQueryParams().getFirst("state");
        assertThat(location(browser.perform(get(URI.create("/social/callback/google?error=access_denied&state=" + state)))))
                .endsWith("/signin?error=social");
    }

    @Test
    void 인가_요청은_등록한_주소와_PKCE_nonce_를_쓰고_이메일만_달라고_한다() throws Exception {
        var query = UriComponentsBuilder.fromUriString(new Browser().startGoogle()).build().getQueryParams();
        assertThat(query.getFirst("redirect_uri")).isEqualTo("http://localhost:5175/social/callback/google");
        assertThat(query.getFirst("code_challenge_method")).isEqualTo("S256");
        assertThat(query.getFirst("nonce")).isNotBlank();
        assertThat(query.getFirst("scope")).isEqualTo("openid%20email");
    }

    @Test
    void 소셜_로그인_없이는_마무리할_수_없고_CSRF_가_없으면_403_모르는_회사는_404() throws Exception {
        Browser browser = new Browser();
        assertThat(browser.post("/social/signup/codes", Map.of("email", email)).getResponse().getStatus()).isEqualTo(404);
        assertThat(browser.post("/social/signup/link", Map.of()).getResponse().getStatus()).isEqualTo(404);
        browser.google(subject, email);
        assertThat(browser.perform(post("/social/signup/codes").contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"" + email + "\"}")).getResponse().getStatus()).isEqualTo(403);
        assertThat(browser.perform(get("/social/authorization/kakao")).getResponse().getStatus()).isEqualTo(404);
        assertThat(body(browser.perform(get("/csrf"))).get("socialProviders").get(0).asString()).isEqualTo("google");
    }

    private UUID userIdOf(String subject) {
        return jdbc.sql("select user_id from user_identities where provider = 'GOOGLE' and provider_subject = ?")
                .param(subject).query(UUID.class).single();
    }

    private JsonNode body(MvcResult result) throws Exception {
        return json.readTree(result.getResponse().getContentAsString(StandardCharsets.UTF_8));
    }

    private static String location(MvcResult result) {
        return result.getResponse().getHeader(HttpHeaders.LOCATION);
    }

    /** SSO 세션 쿠키를 들고 다니는 브라우저 */
    private class Browser {

        private Cookie session;

        MvcResult perform(MockHttpServletRequestBuilder request) throws Exception {
            if (session != null) {
                request.cookie(session);
            }
            MvcResult result = mvc.perform(request).andReturn();
            for (String header : result.getResponse().getHeaders(HttpHeaders.SET_COOKIE)) {
                if (header.startsWith("AUTH_SESSION=")) {
                    session = new Cookie("AUTH_SESSION", header.substring("AUTH_SESSION=".length(), header.indexOf(';')));
                }
            }
            return result;
        }

        String csrf() throws Exception {
            return body(perform(get("/csrf"))).get("token").asString();
        }

        MvcResult post(String path, Map<String, String> body) throws Exception {
            String csrf = csrf();
            return perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post(path)
                    .header("X-CSRF-TOKEN", csrf).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body)));
        }

        void openAuthorize() throws Exception {
            URI uri = UriComponentsBuilder.fromPath("/oauth2/authorize").queryParam("response_type", "code")
                    .queryParam("client_id", "scripts").queryParam("redirect_uri", "http://127.0.0.1/scripts/callback")
                    .queryParam("scope", "openid").queryParam("state", "s")
                    .queryParam("code_challenge", "E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM")
                    .queryParam("code_challenge_method", "S256").encode().build().toUri();
            assertThat(location(perform(get(uri).accept(MediaType.TEXT_HTML)))).endsWith("/signin");
        }

        /** 회사의 로그인 주소 */
        String startGoogle() throws Exception {
            return location(perform(get("/social/authorization/google")));
        }

        /** 회사에서 로그인하고 돌아올 주소 (path + query) */
        String callback(String subject, String email) throws Exception {
            String form = "username=" + subject + "&claims="
                    + URLEncoder.encode("{\"email\":\"" + email + "\"}", StandardCharsets.UTF_8);
            try (HttpClient http = HttpClient.newHttpClient()) {
                String back = http.send(HttpRequest.newBuilder(URI.create(startGoogle()))
                                .header("Content-Type", "application/x-www-form-urlencoded")
                                .POST(HttpRequest.BodyPublishers.ofString(form)).build(), HttpResponse.BodyHandlers.discarding())
                        .headers().firstValue("Location").orElseThrow();
                URI uri = URI.create(back);
                return uri.getRawPath() + "?" + uri.getRawQuery();
            }
        }

        /** 구글로 로그인하고 우리 쪽에서 이어 간 주소 */
        String google(String subject, String email) throws Exception {
            return location(perform(get(URI.create(callback(subject, email)))));
        }

        JsonNode verifyEmail(String email) throws Exception {
            assertThat(post("/social/signup/codes", Map.of("email", email)).getResponse().getStatus()).isEqualTo(202);
            String code = code(email);
            MvcResult wrong = post("/social/signup/email",
                    Map.of("email", email, "emailCode", code.equals("000000") ? "111111" : "000000"));
            assertThat(wrong.getResponse().getStatus()).isEqualTo(400);
            assertThat(body(wrong).get("type").asString()).isEqualTo("urn:commerce-saga:problem:invalid-email-code");
            MvcResult verified = post("/social/signup/email", Map.of("email", email, "emailCode", code));
            assertThat(verified.getResponse().getStatus()).isEqualTo(200);
            return body(verified);
        }

        private String code(String email) throws Exception {
            URI uri = URI.create("http://" + mailpit.getHost() + ":" + mailpit.getMappedPort(8025)
                    + "/api/v1/search?query=to:" + email);
            try (HttpClient http = HttpClient.newHttpClient()) {
                String found = http.send(HttpRequest.newBuilder(uri).build(), HttpResponse.BodyHandlers.ofString()).body();
                return json.readTree(found).get("messages").get(0).get("Subject").asString().replaceAll("\\D", "");
            }
        }
    }
}
