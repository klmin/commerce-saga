package com.klmin.commerce.authservice;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

import com.klmin.commerce.authservice.auth.application.LastLoginMethodException;
import com.klmin.commerce.authservice.auth.application.port.in.ManageAccountUseCase;
import com.klmin.commerce.authservice.auth.application.port.in.ManageDevicesUseCase;
import com.klmin.commerce.authservice.auth.domain.SocialIdentity;
import com.klmin.commerce.authservice.auth.domain.SocialProvider;
import jakarta.servlet.http.Cookie;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.function.Supplier;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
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

/** 가짜 OIDC 서버(mock-oauth2-server)를 구글·카카오·네이버 자리에 두고 소셜 로그인 전체를 돈다 (ADR 0044) */
@SpringBootTest(
        properties = {
            "auth.cookie.secure=false",
            "outbox.relay.fixed-delay=1h",
            "auth.jwt.dev-key-file=",
            "auth.oauth.backchannel-logout.retry.enabled=false",
            "auth.email-verification.max-sends-per-client=1000"
        })
@AutoConfigureMockMvc
@Import({
    TestcontainersConfiguration.class,
    EmailVerificationIntegrationTest.MailpitConfiguration.class,
    SocialLoginIntegrationTest.MockOidcConfiguration.class
})
@Testcontainers(disabledWithoutDocker = true)
class SocialLoginIntegrationTest {

    @TestConfiguration(proxyBeanMethods = false)
    static class MockOidcConfiguration {

        @Bean
        GenericContainer<?> mockOidc() {
            return new GenericContainer<>(DockerImageName.parse("ghcr.io/navikt/mock-oauth2-server:8.1.0"))
                    .withEnv("JSON_CONFIG", "{\"interactiveLogin\":true}")
                    .withExposedPorts(8080)
                    .waitingFor(Wait.forHttp("/isalive").forPort(8080));
        }

        @Bean
        DynamicPropertyRegistrar mockOidcAddress(@Qualifier("mockOidc") GenericContainer<?> mockOidc) {
            return registry -> {
                for (String provider : List.of("google", "kakao", "naver")) {
                    String client = "auth.social.providers." + provider + ".";
                    Supplier<String> issuer =
                            () -> "http://" + mockOidc.getHost() + ":" + mockOidc.getMappedPort(8080) + "/" + provider;
                    registry.add(client + "client-id", () -> "test-client");
                    registry.add(client + "client-secret", () -> "test-secret");
                    registry.add(client + "authorization-uri", () -> issuer.get() + "/authorize");
                    registry.add(client + "token-uri", () -> issuer.get() + "/token");
                    if (provider.equals("naver")) {
                        registry.add(client + "user-info-uri", () -> issuer.get() + "/userinfo");
                    } else {
                        registry.add(client + "issuer", issuer::get);
                        registry.add(client + "jwk-set-uri", () -> issuer.get() + "/jwks");
                    }
                }
            };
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

    @Autowired
    ManageAccountUseCase accounts;

    private final JsonMapper json = JsonMapper.builder().build();
    private final String subject = UUID.randomUUID().toString();
    private final String email = "s" + subject.substring(0, 8) + "@example.com";

    @Test
    void 첫_로그인은_이메일_코드와_닉네임으로_가입하고_다음부터는_바로_로그인된다() throws Exception {
        Browser browser = new Browser();
        browser.openAuthorize(); // 앱에서 시작한 로그인
        assertThat(browser.google(subject, email)).endsWith("/social-signup");

        // 아직 우리 회원이 아니다. subject 가 userId 와 같은 모양(UUID)이어도 로그인한 것이 되지 않는다
        assertThat(browser.perform(get("/sessions").accept(MediaType.APPLICATION_JSON))
                        .getResponse()
                        .getStatus())
                .isEqualTo(401);
        JsonNode pending = body(browser.perform(get("/social/signup")));
        assertThat(pending.get("provider").asString()).isEqualTo("google");
        assertThat(pending.get("email").asString()).isEqualTo(email);
        assertThat(pending.get("verified").asBoolean()).isFalse();
        assertThat(pending.get("nickname").asString()).matches("[가-힣]+[0-9]{4}");

        // 이메일을 인증하기 전에는 가입할 수 없다
        assertThat(browser.post("/social/signup", Map.of("nickname", "푸른고래"))
                        .getResponse()
                        .getStatus())
                .isEqualTo(409);
        JsonNode verified = browser.verifyEmail(email);
        assertThat(verified.get("verified").asBoolean()).isTrue();
        assertThat(verified.get("registered").asBoolean()).isFalse();
        assertThat(browser.post("/social/signup", Map.of("nickname", "관리자"))
                        .getResponse()
                        .getStatus())
                .isEqualTo(400);

        MvcResult joined = browser.post("/social/signup", Map.of("nickname", "푸른고래"));
        assertThat(joined.getResponse().getStatus()).isEqualTo(200);
        assertThat(body(joined).get("redirectTo").asString()).startsWith("/oauth2/authorize?");
        assertThat(browser.perform(get("/sessions").accept(MediaType.APPLICATION_JSON))
                        .getResponse()
                        .getStatus())
                .isEqualTo(200);
        assertThat(browser.perform(get("/social/signup")).getResponse().getStatus())
                .isEqualTo(404);

        UUID userId = userIdOf(subject);
        assertThat(jdbc.sql("""
                select count(*) from users where id = ? and login_id is null and password_hash is null
                and email = ? and email_verified_at is not null and nickname = '푸른고래'""").params(userId, email).query(Long.class).single())
                .isEqualTo(1);
        assertThat(jdbc.sql("select count(*) from outbox where aggregateid = ?")
                        .param(userId.toString())
                        .query(Long.class)
                        .single())
                .isEqualTo(1);
        // 저장된 인가 요청으로 돌아가면 인가 코드가 나온다
        MvcResult code = browser.perform(
                get(URI.create(body(joined).get("redirectTo").asString())).accept(MediaType.TEXT_HTML));
        assertThat(location(code)).startsWith("http://127.0.0.1/scripts/callback?code=");

        Browser another = new Browser();
        another.openAuthorize();
        assertThat(another.google(subject, "changed@example.com")).contains("/oauth2/authorize?");
        assertThat(another.perform(get("/sessions").accept(MediaType.APPLICATION_JSON))
                        .getResponse()
                        .getStatus())
                .isEqualTo(200);
    }

    @ParameterizedTest
    @CsvSource(
            delimiter = '|',
            quoteCharacter = '`',
            value = {
                "kakao | {\"email\":\"%s\"}",
                "naver | {\"resultcode\":\"00\",\"response\":{\"id\":\"%s\",\"email\":\"%s\"}}"
            })
    void 카카오와_네이버도_같은_흐름으로_가입하고_회사마다_다른_사용자로_본다(String provider, String claims) throws Exception {
        String body = provider.equals("naver") ? claims.formatted(subject, email) : claims.formatted(email);
        Browser browser = new Browser();
        assertThat(browser.login(provider, subject, body)).endsWith("/social-signup");
        JsonNode pending = body(browser.perform(get("/social/signup")));
        assertThat(pending.get("provider").asString()).isEqualTo(provider);
        assertThat(pending.get("email").asString()).isEqualTo(email);
        browser.verifyEmail(email);
        assertThat(browser.post("/social/signup", Map.of("nickname", "푸른고래"))
                        .getResponse()
                        .getStatus())
                .isEqualTo(200);

        Browser again = new Browser();
        assertThat(again.login(provider, subject, body)).doesNotEndWith("/social-signup");
        assertThat(again.perform(get("/sessions").accept(MediaType.APPLICATION_JSON))
                        .getResponse()
                        .getStatus())
                .isEqualTo(200);
        // 사용자 id 가 같아도 회사가 다르면 모르는 사람이다
        assertThat(new Browser().google(subject, email)).endsWith("/social-signup");
    }

    @Test
    void 회사가_이메일을_주지_않아도_직접_넣어_가입할_수_있다() throws Exception {
        Browser browser = new Browser();
        assertThat(browser.login("naver", "ignored", "{\"response\":{\"id\":\"" + subject + "\"}}"))
                .endsWith("/social-signup");
        assertThat(body(browser.perform(get("/social/signup"))).path("email").asString(""))
                .isEmpty();
        assertThat(browser.verifyEmail(email).get("verified").asBoolean()).isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = {"{}", "{\"response\":{}}", "{\"response\":{\"id\":\" \"}}"})
    void 네이버가_사용자_id_를_주지_않으면_로그인_실패다(String claims) throws Exception {
        assertThat(new Browser().login("naver", subject, claims)).endsWith("/signin?error=social");
    }

    @Test
    void 이메일이_기존_회원과_같으면_코드를_맞힌_뒤에_알리고_연결하면_그_회원으로_로그인된다() throws Exception {
        String loginId = "g" + subject.substring(0, 8);
        UUID member = UUID.randomUUID();
        jdbc.sql("""
                insert into users (id, login_id, password_hash, status, email, email_verified_at, created_at, updated_at)
                values (?, ?, 'hash', 'ACTIVE', ?, now(), now(), now())""").params(member, loginId, email).update();
        jdbc.sql("insert into user_roles (user_id, role) values (?, 'USER')")
                .param(member)
                .update();

        Browser browser = new Browser();
        browser.google(subject, email);
        assertThat(body(browser.perform(get("/social/signup")))
                        .get("registered")
                        .asBoolean())
                .isFalse();
        assertThat(browser.post("/social/signup/link", Map.of()).getResponse().getStatus())
                .isEqualTo(409);

        assertThat(browser.verifyEmail(email).get("registered").asBoolean()).isTrue();
        assertThat(browser.post("/social/signup", Map.of("nickname", "푸른고래"))
                        .getResponse()
                        .getStatus())
                .isEqualTo(409);
        assertThat(browser.post("/social/signup/link", Map.of()).getResponse().getStatus())
                .isEqualTo(200);

        assertThat(userIdOf(subject)).isEqualTo(member);
        assertThat(browser.perform(get("/sessions").accept(MediaType.APPLICATION_JSON))
                        .getResponse()
                        .getStatus())
                .isEqualTo(200);
    }

    @Test
    void 다른_이메일로_코드를_보내면_앞서_인증한_이메일로는_가입할_수_없다() throws Exception {
        Browser browser = new Browser();
        browser.google(subject, email);
        assertThat(browser.verifyEmail(email).get("verified").asBoolean()).isTrue();

        assertThat(browser.post("/social/signup/codes", Map.of("email", " Other-" + email + " "))
                        .getResponse()
                        .getStatus())
                .isEqualTo(202);
        JsonNode pending = body(browser.perform(get("/social/signup")));
        assertThat(pending.get("verified").asBoolean()).isFalse();
        assertThat(pending.get("email").asString()).isEqualTo("other-" + email);
        assertThat(browser.post("/social/signup", Map.of("nickname", "푸른고래"))
                        .getResponse()
                        .getStatus())
                .isEqualTo(409);
    }

    @Test
    void 이미_로그인한_브라우저에서_모르는_소셜_계정이_와도_로그인과_기기_기록은_그대로다() throws Exception {
        Browser browser = new Browser();
        browser.google(subject, email);
        browser.verifyEmail(email);
        assertThat(browser.post("/social/signup", Map.of("nickname", "푸른고래"))
                        .getResponse()
                        .getStatus())
                .isEqualTo(200);
        Cookie signedIn = browser.session;

        assertThat(browser.google("unknown-" + subject, "unknown-" + email)).endsWith("/login");
        assertThat(browser.perform(get("/social/signup")).getResponse().getStatus())
                .isEqualTo(404);
        assertThat(browser.session.getValue()).isEqualTo(signedIn.getValue());

        // 비밀번호 재설정이 쓰는 모든 기기 로그아웃이 이 세션에도 닿는다
        devices.logoutOthers(userIdOf(subject), null);
        assertThat(browser.perform(get("/sessions").accept(MediaType.APPLICATION_JSON))
                        .getResponse()
                        .getStatus())
                .isEqualTo(401);
    }

    @Test
    void 내_계정에서_시작한_연결만_지금_회원에_붙고_세션과_기기는_그대로다() throws Exception {
        Browser browser = signedUp(subject, email);
        UUID member = userIdOf(subject);
        Cookie session = browser.session;
        String kakao = "{\"email\":\"other-" + email + "\"}";

        // 연결을 누르지 않고 온 소셜 로그인은 붙이지 않는다
        assertThat(browser.login("kakao", "k-" + subject, kakao)).endsWith("/login");
        assertThat(identities(member)).containsExactly("GOOGLE");
        // 카카오 연결을 눌렀는데 네이버로 돌아왔다. 표시는 한 번 쓰고 버린다
        assertThat(browser.startLink("kakao")).isEqualTo(204);
        assertThat(browser.login("naver", "n", "{\"response\":{\"id\":\"n-" + subject + "\"}}"))
                .endsWith("/login");
        assertThat(browser.login("kakao", "k-" + subject, kakao)).endsWith("/login");
        assertThat(identities(member)).containsExactly("GOOGLE");

        assertThat(browser.startLink("kakao")).isEqualTo(204);
        assertThat(browser.login("kakao", "k-" + subject, kakao)).endsWith("/my-account?linked=kakao");
        assertThat(identities(member)).containsExactly("GOOGLE", "KAKAO");
        assertThat(browser.session.getValue()).isEqualTo(session.getValue());
        assertThat(browser.status(get("/sessions"))).isEqualTo(200);
        JsonNode profile = body(browser.perform(get("/account/profile")));
        assertThat(profile.get("email").asString()).isEqualTo(email);
        assertThat(profile.get("loginId").isNull()).isTrue();
        assertThat(profile.get("identities"))
                .extracting(i -> i.get("provider").asString())
                .containsExactly("google", "kakao");

        // 새로 붙인 수단으로 같은 회원에 로그인되고, 하나를 떼면 남은 하나는 뗄 수 없다
        Browser another = new Browser();
        another.login("kakao", "k-" + subject, kakao);
        assertThat(body(another.perform(get("/account/profile"))).get("email").asString())
                .isEqualTo(email);
        assertThat(browser.unlink("google")).isEqualTo(204);
        assertThat(browser.unlink("kakao")).isEqualTo(409);
        assertThat(identities(member)).containsExactly("KAKAO");
        assertThat(new Browser().google(subject, email)).endsWith("/social-signup");
    }

    @Test
    void 다른_회원에_붙은_소셜_계정이나_같은_회사의_두_번째_계정은_연결되지_않고_취소하면_내_계정으로_돌아온다() throws Exception {
        signedUp("other-" + subject, "other-" + email);
        Browser browser = signedUp(subject, email);

        browser.startLink("google");
        assertThat(browser.google("other-" + subject, "other-" + email)).endsWith("/my-account?error=in-use");
        browser.startLink("google");
        assertThat(browser.google("second-" + subject, email)).endsWith("/my-account?error=already-linked");
        assertThat(body(browser.perform(get("/account/profile"))).get("email").asString())
                .isEqualTo(email);

        browser.startLink("kakao");
        String state = UriComponentsBuilder.fromUriString(browser.start("kakao"))
                .build()
                .getQueryParams()
                .getFirst("state");
        assertThat(location(
                        browser.perform(get(URI.create("/social/callback/kakao?error=access_denied&state=" + state)))))
                .endsWith("/my-account?error=social");
    }

    @Test
    void 로그인_수단_둘을_동시에_해제해도_하나는_남는다() throws Exception {
        signedUp(subject, email);
        UUID member = userIdOf(subject);
        accounts.linkSocial(member, new SocialIdentity(SocialProvider.KAKAO, "k-" + subject));
        CyclicBarrier together = new CyclicBarrier(2);
        try (ExecutorService pool = Executors.newFixedThreadPool(2)) {
            List<Future<Boolean>> results = pool.invokeAll(Stream.of(SocialProvider.GOOGLE, SocialProvider.KAKAO)
                    .<Callable<Boolean>>map(provider -> () -> {
                        together.await();
                        try {
                            accounts.unlinkSocial(member, provider);
                            return true;
                        } catch (LastLoginMethodException e) {
                            return false;
                        }
                    })
                    .toList());
            assertThat(List.of(results.get(0).get(), results.get(1).get())).containsExactlyInAnyOrder(true, false);
        }
        assertThat(identities(member)).hasSize(1);
    }

    @Test
    void 내_계정에서_닉네임을_바꾸고_비어_있는_이메일을_등록한다() throws Exception {
        Browser browser = signedUp(subject, email);
        jdbc.sql("update users set email = null, email_verified_at = null where id = ?")
                .param(userIdOf(subject))
                .update();

        MvcResult renamed = browser.send(put("/account/nickname"), Map.of("nickname", " 새이름 "));
        assertThat(body(renamed).get("nickname").asString()).isEqualTo("새이름");
        assertThat(browser.send(put("/account/nickname"), Map.of("nickname", "관리자"))
                        .getResponse()
                        .getStatus())
                .isEqualTo(400);
        assertThat(browser.send(put("/account/nickname"), Map.of("nickname", "새 이름"))
                        .getResponse()
                        .getStatus())
                .isEqualTo(400);

        String another = "new-" + email;
        assertThat(browser.post("/account/email/codes", Map.of("email", another))
                        .getResponse()
                        .getStatus())
                .isEqualTo(202);
        String code = browser.code(another);
        MvcResult wrong = browser.post(
                "/account/email", Map.of("email", another, "emailCode", code.equals("000000") ? "111111" : "000000"));
        assertThat(wrong.getResponse().getStatus()).isEqualTo(400);
        assertThat(body(wrong).get("type").asString()).isEqualTo("urn:commerce-saga:problem:invalid-email-code");
        assertThat(browser.post("/account/email", Map.of("email", another, "emailCode", code))
                        .getResponse()
                        .getStatus())
                .isEqualTo(204);
        assertThat(browser.post("/account/email/codes", Map.of("email", "x" + another))
                        .getResponse()
                        .getStatus())
                .isEqualTo(409);

        JsonNode profile = body(browser.perform(get("/account/profile")));
        assertThat(profile.get("nickname").asString()).isEqualTo("새이름");
        assertThat(profile.get("email").asString()).isEqualTo(another);
    }

    @Test
    void 내_계정_API_는_로그인과_CSRF_가_필요하고_여는_주소는_로그인을_거쳐_돌아온다() throws Exception {
        Browser guest = new Browser();
        assertThat(guest.status(get("/account/profile"))).isEqualTo(401);
        assertThat(guest.startLink("kakao")).isEqualTo(401);
        assertThat(location(guest.perform(get("/account/login").accept(MediaType.TEXT_HTML))))
                .endsWith("/signin");
        guest.google(subject, email);
        guest.verifyEmail(email);
        assertThat(body(guest.post("/social/signup", Map.of("nickname", "푸른고래")))
                        .get("redirectTo")
                        .asString())
                .isEqualTo("/account/login");
        assertThat(location(guest.perform(get("/account/login")))).endsWith("/my-account");

        assertThat(guest.status(post("/account/identities/kakao"))).isEqualTo(403);
        assertThat(guest.startLink("unknown")).isEqualTo(404);
        assertThat(guest.unlink("unknown")).isEqualTo(404);
    }

    private Browser signedUp(String subject, String email) throws Exception {
        Browser browser = new Browser();
        browser.google(subject, email);
        browser.verifyEmail(email);
        assertThat(browser.post("/social/signup", Map.of("nickname", "푸른고래"))
                        .getResponse()
                        .getStatus())
                .isEqualTo(200);
        return browser;
    }

    private List<String> identities(UUID member) {
        return jdbc.sql("select provider from user_identities where user_id = ? order by provider")
                .param(member)
                .query(String.class)
                .list();
    }

    @Test
    void 다른_브라우저가_받은_코드나_위조한_state_로는_로그인되지_않는다() throws Exception {
        Browser attacker = new Browser();
        String callback = attacker.callback("google", subject, "{\"email\":\"" + email + "\"}");

        Browser victim = new Browser();
        victim.csrf();
        assertThat(location(victim.perform(get(URI.create(callback))))).endsWith("/signin?error=social");
        assertThat(victim.perform(get("/social/signup")).getResponse().getStatus())
                .isEqualTo(404);
    }

    @Test
    void 회사_화면에서_취소하면_로그인_화면으로_돌아온다() throws Exception {
        Browser browser = new Browser();
        String state = UriComponentsBuilder.fromUriString(browser.start("google"))
                .build()
                .getQueryParams()
                .getFirst("state");
        assertThat(location(
                        browser.perform(get(URI.create("/social/callback/google?error=access_denied&state=" + state)))))
                .endsWith("/signin?error=social");
    }

    @Test
    void 인가_요청은_등록한_주소와_PKCE_nonce_를_쓰고_이메일만_달라고_한다() throws Exception {
        var query = UriComponentsBuilder.fromUriString(new Browser().start("google"))
                .build()
                .getQueryParams();
        assertThat(query.getFirst("redirect_uri")).isEqualTo("http://localhost:5175/social/callback/google");
        assertThat(query.getFirst("code_challenge_method")).isEqualTo("S256");
        assertThat(query.getFirst("nonce")).isNotBlank();
        assertThat(query.getFirst("scope")).isEqualTo("openid%20email");

        // Kakao 는 쉼표로 나눈다. OIDC(nonce)인 것은 그대로다
        var kakao = UriComponentsBuilder.fromUriString(new Browser().start("kakao"))
                .build()
                .getQueryParams();
        assertThat(kakao.getFirst("scope")).isIn("openid,account_email", "openid%2Caccount_email");
        assertThat(kakao.getFirst("nonce")).isNotBlank();
        // Naver 는 받을 항목을 콘솔에서 정한다
        assertThat(UriComponentsBuilder.fromUriString(new Browser().start("naver"))
                        .build()
                        .getQueryParams())
                .doesNotContainKey("scope")
                .containsKeys("state", "code_challenge");
    }

    @Test
    void 소셜_로그인_없이는_마무리할_수_없고_CSRF_가_없으면_403_모르는_회사는_404() throws Exception {
        Browser browser = new Browser();
        assertThat(browser.post("/social/signup/codes", Map.of("email", email))
                        .getResponse()
                        .getStatus())
                .isEqualTo(404);
        assertThat(browser.post("/social/signup/link", Map.of()).getResponse().getStatus())
                .isEqualTo(404);
        browser.google(subject, email);
        assertThat(browser.perform(post("/social/signup/codes")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"email\":\"" + email + "\"}"))
                        .getResponse()
                        .getStatus())
                .isEqualTo(403);
        assertThat(browser.perform(get("/social/authorization/unknown"))
                        .getResponse()
                        .getStatus())
                .isEqualTo(404);
        assertThat(body(browser.perform(get("/csrf"))).get("socialProviders").toString())
                .isEqualTo("[\"google\",\"kakao\",\"naver\"]");
    }

    private UUID userIdOf(String subject) {
        return jdbc.sql("select user_id from user_identities where provider = 'GOOGLE' and provider_subject = ?")
                .param(subject)
                .query(UUID.class)
                .single();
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
                    session =
                            new Cookie("AUTH_SESSION", header.substring("AUTH_SESSION=".length(), header.indexOf(';')));
                }
            }
            return result;
        }

        String csrf() throws Exception {
            return body(perform(get("/csrf"))).get("token").asString();
        }

        int status(MockHttpServletRequestBuilder request) throws Exception {
            return perform(request.accept(MediaType.APPLICATION_JSON))
                    .getResponse()
                    .getStatus();
        }

        int startLink(String provider) throws Exception {
            return post("/account/identities/" + provider, Map.of())
                    .getResponse()
                    .getStatus();
        }

        int unlink(String provider) throws Exception {
            return send(delete("/account/identities/" + provider), Map.of())
                    .getResponse()
                    .getStatus();
        }

        MvcResult post(String path, Map<String, String> body) throws Exception {
            return send(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post(path), body);
        }

        MvcResult send(MockHttpServletRequestBuilder request, Map<String, String> body) throws Exception {
            String csrf = csrf();
            return perform(request.header("X-CSRF-TOKEN", csrf)
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(json.writeValueAsString(body)));
        }

        void openAuthorize() throws Exception {
            URI uri = UriComponentsBuilder.fromPath("/oauth2/authorize")
                    .queryParam("response_type", "code")
                    .queryParam("client_id", "scripts")
                    .queryParam("redirect_uri", "http://127.0.0.1/scripts/callback")
                    .queryParam("scope", "openid")
                    .queryParam("state", "s")
                    .queryParam("code_challenge", "E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM")
                    .queryParam("code_challenge_method", "S256")
                    .encode()
                    .build()
                    .toUri();
            assertThat(location(perform(get(uri).accept(MediaType.TEXT_HTML)))).endsWith("/signin");
        }

        /** 회사의 로그인 주소 */
        String start(String provider) throws Exception {
            return location(perform(get("/social/authorization/" + provider)));
        }

        /** 회사에서 로그인하고 돌아올 주소 (path + query) */
        String callback(String provider, String subject, String claims) throws Exception {
            String form = "username=" + subject + "&claims=" + URLEncoder.encode(claims, StandardCharsets.UTF_8);
            // 가짜 서버는 Kakao 처럼 쉼표로 나눈 scope 에서 openid 를 알아보지 못해 ID token 을 주지 않는다
            String consent = start(provider).replaceFirst("(scope=openid)(,|%2C)", "$1%20");
            try (HttpClient http = HttpClient.newHttpClient()) {
                String back = http.send(
                                HttpRequest.newBuilder(URI.create(consent))
                                        .header("Content-Type", "application/x-www-form-urlencoded")
                                        .POST(HttpRequest.BodyPublishers.ofString(form))
                                        .build(),
                                HttpResponse.BodyHandlers.discarding())
                        .headers()
                        .firstValue("Location")
                        .orElseThrow();
                URI uri = URI.create(back);
                return uri.getRawPath() + "?" + uri.getRawQuery();
            }
        }

        /** 구글로 로그인하고 우리 쪽에서 이어 간 주소 */
        String google(String subject, String email) throws Exception {
            return login("google", subject, "{\"email\":\"" + email + "\"}");
        }

        /** 회사로 로그인하고 우리 쪽에서 이어 간 주소. Naver 는 사용자 정보 API 의 답이 claims 다 */
        String login(String provider, String subject, String claims) throws Exception {
            return location(perform(get(URI.create(callback(provider, subject, claims)))));
        }

        JsonNode verifyEmail(String email) throws Exception {
            assertThat(post("/social/signup/codes", Map.of("email", email))
                            .getResponse()
                            .getStatus())
                    .isEqualTo(202);
            String code = code(email);
            MvcResult wrong = post(
                    "/social/signup/email",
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
                String found = http.send(HttpRequest.newBuilder(uri).build(), HttpResponse.BodyHandlers.ofString())
                        .body();
                return json.readTree(found)
                        .get("messages")
                        .get(0)
                        .get("Subject")
                        .asString()
                        .replaceAll("\\D", "");
            }
        }
    }
}
