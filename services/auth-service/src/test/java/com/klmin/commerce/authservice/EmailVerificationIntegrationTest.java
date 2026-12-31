package com.klmin.commerce.authservice;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.klmin.commerce.authservice.auth.application.DuplicateEmailException;
import com.klmin.commerce.authservice.auth.application.port.out.EmailCodePort;
import com.klmin.commerce.authservice.auth.application.port.out.RateLimitPort;
import com.klmin.commerce.authservice.auth.application.port.out.UserPort;
import com.klmin.commerce.authservice.auth.domain.EmailAddress;
import com.klmin.commerce.authservice.auth.domain.Nickname;
import com.klmin.commerce.authservice.auth.domain.User;
import com.klmin.commerce.authservice.auth.domain.UserId;
import com.klmin.commerce.authservice.auth.domain.VerifiedEmail;
import jakarta.servlet.http.Cookie;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.DynamicPropertyRegistrar;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** 가입 화면처럼 코드를 받고(실제 SMTP → Mailpit) 그 코드로 가입한다. 저장소 어댑터(Redis·Postgres)도 여기서 본다 (ADR 0044) */
@SpringBootTest(
        properties = {
            "auth.cookie.secure=false",
            "outbox.relay.fixed-delay=1h",
            "auth.jwt.dev-key-file=",
            "auth.oauth.backchannel-logout.retry.enabled=false"
        })
@AutoConfigureMockMvc
@Import({TestcontainersConfiguration.class, EmailVerificationIntegrationTest.MailpitConfiguration.class})
@Testcontainers(disabledWithoutDocker = true)
class EmailVerificationIntegrationTest {

    @TestConfiguration(proxyBeanMethods = false)
    static class MailpitConfiguration {

        @Bean
        GenericContainer<?> mailpit() {
            return new GenericContainer<>(DockerImageName.parse("axllent/mailpit:v1.31.0"))
                    .withExposedPorts(1025, 8025)
                    .waitingFor(Wait.forHttp("/readyz").forPort(8025));
        }

        @Bean
        DynamicPropertyRegistrar mailpitAddress(GenericContainer<?> mailpit) {
            return registry -> {
                registry.add("spring.mail.host", mailpit::getHost);
                registry.add("spring.mail.port", () -> mailpit.getMappedPort(1025));
            };
        }
    }

    @Autowired
    MockMvc mvc;

    @Autowired
    GenericContainer<?> mailpit;

    @Autowired
    JdbcClient jdbc;

    @Autowired
    UserPort users;

    @Autowired
    EmailCodePort codes;

    @Autowired
    RateLimitPort limits;

    private final JsonMapper json = JsonMapper.builder().build();
    private final String loginId =
            "e" + UUID.randomUUID().toString().replace("-", "").substring(0, 12);
    private final String email = loginId + "@example.com";

    /** 비밀번호가 저장소에 공개된 시드 계정은 설정을 켠 로컬·CI 에만 있다. 이 테스트는 Flyway 위치를 정하지 않아 기본값으로 뜬다 */
    @Test
    void 기본_설정으로_뜨면_개발용_시드_계정과_최고_관리자가_없다() {
        assertThat(jdbc.sql("""
                        select count(*) from users
                        where login_id in ('user1', 'user2', 'user3', 'user4', 'admin')""").query(Long.class).single()).isZero();
        assertThat(jdbc.sql("select count(*) from user_roles where role in ('ADMIN', 'SUPER_ADMIN')")
                        .query(Long.class)
                        .single())
                .isZero();
    }

    private record Session(Cookie cookie, String csrf) {}

    private Session open() throws Exception {
        MvcResult result = mvc.perform(get("/csrf")).andReturn();
        JsonNode body = json.readTree(result.getResponse().getContentAsString());
        assertThat(body.get("emailVerification").asBoolean()).isTrue();
        return new Session(sessionOf(result), body.get("token").asString());
    }

    private MvcResult requestCode(Session session, String email) throws Exception {
        return postJson(session, "/account/email-codes", Map.of("email", email));
    }

    private MvcResult reset(Session session, String code) throws Exception {
        return postJson(
                session,
                "/account/password-resets",
                Map.of("email", email, "emailCode", code, "newPassword", "password2"));
    }

    private MvcResult postJson(Session session, String path, Map<String, String> body) throws Exception {
        return mvc.perform(post(path)
                        .cookie(session.cookie())
                        .header("X-CSRF-TOKEN", session.csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(body)))
                .andReturn();
    }

    private int sessions(Cookie cookie) throws Exception {
        return mvc.perform(get("/sessions").cookie(cookie))
                .andReturn()
                .getResponse()
                .getStatus();
    }

    /** 새 브라우저에서 로그인 폼을 보내고 돌아온 주소 */
    private String login(String password) throws Exception {
        Session session = open();
        return mvc.perform(post("/login")
                        .cookie(session.cookie())
                        .param("_csrf", session.csrf())
                        .param("username", loginId)
                        .param("password", password))
                .andReturn()
                .getResponse()
                .getHeader("Location");
    }

    private String lastCode(String to) throws Exception {
        return lastMail(to).get("Subject").asString().replaceAll("\\D", "");
    }

    private static Cookie sessionOf(MvcResult result) {
        String cookie = result.getResponse().getHeader("Set-Cookie");
        return new Cookie("AUTH_SESSION", cookie.substring(cookie.indexOf('=') + 1, cookie.indexOf(';')));
    }

    private String signUp(Session session, String loginId, String email, String code) throws Exception {
        return mvc.perform(post("/signup")
                        .cookie(session.cookie())
                        .param("_csrf", session.csrf())
                        .param("loginId", loginId)
                        .param("password", "password1")
                        .param("email", email)
                        .param("emailCode", code))
                .andReturn()
                .getResponse()
                .getHeader("Location");
    }

    private JsonNode lastMail(String to) throws Exception {
        URI uri = URI.create(
                "http://" + mailpit.getHost() + ":" + mailpit.getMappedPort(8025) + "/api/v1/search?query=to:" + to);
        try (HttpClient http = HttpClient.newHttpClient()) {
            String body = http.send(HttpRequest.newBuilder(uri).build(), HttpResponse.BodyHandlers.ofString())
                    .body();
            return json.readTree(body).get("messages").get(0);
        }
    }

    @Test
    void 메일로_받은_코드로_가입하면_인증한_이메일이_저장되고_로그인된다() throws Exception {
        Session session = open();
        assertThat(requestCode(session, email.toUpperCase()).getResponse().getStatus())
                .isEqualTo(202);

        JsonNode mail = lastMail(email);
        assertThat(mail.get("From").get("Address").asString()).isEqualTo("no-reply@klmin.dev");
        assertThat(mail.get("ReplyTo").get(0).get("Address").asString()).isEqualTo("help@klmin.dev");
        String code = mail.get("Subject").asString().replaceAll("\\D", "");

        assertThat(signUp(session, loginId, email, code.equals("000000") ? "111111" : "000000"))
                .isEqualTo("register?error=code");
        assertThat(signUp(session, loginId, email, code)).doesNotContain("error");
        assertThat(jdbc.sql(
                                "select count(*) from users where login_id = ? and email = ? and email_verified_at is not null")
                        .params(loginId, email)
                        .query(Long.class)
                        .single())
                .isEqualTo(1);
    }

    @Test
    void 이미_가입된_이메일도_코드_요청의_답은_같고_맞는_코드를_넣은_뒤에_알린다() throws Exception {
        users.save(user(loginId, email));
        Session session = open();

        assertThat(requestCode(session, email).getResponse().getStatus()).isEqualTo(202);
        String code = lastMail(email).get("Subject").asString().replaceAll("\\D", "");
        assertThat(signUp(session, "x" + loginId, email, code)).isEqualTo("register?error=email");
    }

    @Test
    void 화면의_JSON_가입은_틀린_코드와_가입된_이메일을_type_으로_알린다() throws Exception {
        users.save(user(loginId, email));
        Session session = open();
        requestCode(session, email);
        String code = lastCode(email);

        assertThat(problemOf(session, code.equals("000000") ? "111111" : "000000"))
                .isEqualTo("urn:commerce-saga:problem:invalid-email-code");
        assertThat(problemOf(session, code)).isEqualTo("urn:commerce-saga:problem:duplicate-email");
    }

    private String problemOf(Session session, String code) throws Exception {
        MvcResult result = postJson(
                session,
                "/signup",
                Map.of("loginId", "x" + loginId, "password", "password1", "email", email, "emailCode", code));
        return json.readTree(result.getResponse().getContentAsString())
                .get("type")
                .asString();
    }

    @Test
    void 바로_다시_보내면_429_와_Retry_After_형식이_아니면_400_CSRF_가_없으면_403() throws Exception {
        Session session = open();
        requestCode(session, email);
        MvcResult again = requestCode(session, email);
        assertThat(again.getResponse().getStatus()).isEqualTo(429);
        assertThat(Integer.parseInt(again.getResponse().getHeader("Retry-After")))
                .isBetween(1, 60);

        assertThat(requestCode(session, "not-an-email").getResponse().getStatus())
                .isEqualTo(400);
        assertThat(requestCode(new Session(session.cookie(), "forged"), "b" + email)
                        .getResponse()
                        .getStatus())
                .isEqualTo(403);
    }

    @Test
    void 비밀번호를_재설정하면_로그인해_있던_브라우저도_끝나고_새_비밀번호로만_로그인된다() throws Exception {
        Session signedUp = open();
        requestCode(signedUp, email);
        MvcResult signUp = mvc.perform(post("/signup")
                        .cookie(signedUp.cookie())
                        .param("_csrf", signedUp.csrf())
                        .param("loginId", loginId)
                        .param("password", "password1")
                        .param("email", email)
                        .param("emailCode", lastCode(email)))
                .andReturn();
        Cookie signedIn = sessionOf(signUp); // 로그인하면 세션 id 가 바뀐다
        assertThat(sessions(signedIn)).isEqualTo(200);

        // 로그인한 바로 그 브라우저에서 바꾼다
        String csrf = json.readTree(mvc.perform(get("/csrf").cookie(signedIn))
                        .andReturn()
                        .getResponse()
                        .getContentAsString())
                .get("token")
                .asString();
        Session browser = new Session(signedIn, csrf);
        assertThat(postJson(browser, "/account/password-resets/codes", Map.of("email", email))
                        .getResponse()
                        .getStatus())
                .isEqualTo(202);
        String code = lastCode(email);

        MvcResult wrong = reset(browser, code.equals("000000") ? "111111" : "000000");
        assertThat(wrong.getResponse().getStatus()).isEqualTo(400);
        assertThat(json.readTree(wrong.getResponse().getContentAsString())
                        .get("type")
                        .asString())
                .isEqualTo("urn:commerce-saga:problem:invalid-email-code");
        assertThat(reset(browser, code).getResponse().getStatus()).isEqualTo(204);

        assertThat(sessions(signedIn)).isEqualTo(401);
        assertThat(login("password1")).isEqualTo("/signin?error");
        assertThat(login("password2")).doesNotContain("error");
    }

    @Test
    void 가입되지_않은_이메일의_재설정_요청도_202_이고_CSRF_가_없으면_403() throws Exception {
        Session session = open();
        assertThat(postJson(session, "/account/password-resets/codes", Map.of("email", email))
                        .getResponse()
                        .getStatus())
                .isEqualTo(202);
        assertThat(lastMail(email).get("Subject").asString()).isEqualTo("[klmin.dev] 비밀번호 재설정 안내");
        assertThat(reset(new Session(session.cookie(), "forged"), "123456")
                        .getResponse()
                        .getStatus())
                .isEqualTo(403);
    }

    @Test
    void 아이디와_이메일의_유니크_위반을_구분하고_이메일_없는_회원은_여럿일_수_있다() {
        users.save(user(loginId, email));
        assertThatThrownBy(() -> users.save(user("y" + loginId, email))).isInstanceOf(DuplicateEmailException.class);

        users.save(user("z" + loginId, null));
        users.save(user("w" + loginId, null));
        assertThat(users.findByEmail(new EmailAddress(email)).orElseThrow().loginId())
                .isEqualTo(loginId);
        assertThat(users.findByLoginId("z" + loginId).orElseThrow().email()).isNull();
    }

    @Test
    void 코드는_만료되고_맞히면_지워지며_정해진_횟수만큼_틀리면_지워진다() throws Exception {
        codes.save(loginId, "h", Duration.ofMinutes(1));
        assertThat(codes.consume(loginId, "wrong", 2)).isFalse();
        assertThat(codes.consume(loginId, "h", 2)).isTrue();
        assertThat(codes.consume(loginId, "h", 2)).isFalse();

        codes.save(loginId, "h", Duration.ofMinutes(1));
        codes.consume(loginId, "wrong", 2);
        codes.consume(loginId, "wrong", 2);
        assertThat(codes.consume(loginId, "h", 2)).isFalse();

        codes.save(loginId, "h", Duration.ofMillis(50));
        Thread.sleep(100);
        assertThat(codes.consume(loginId, "h", 2)).isFalse();
    }

    @Test
    void 횟수를_넘으면_남은_시간을_알리고_창이_지나면_다시_된다() throws Exception {
        Duration window = Duration.ofMillis(500);
        assertThat(limits.acquire(loginId, 2, window)).isEmpty();
        assertThat(limits.acquire(loginId, 2, window)).isEmpty();
        assertThat(limits.acquire(loginId, 2, window))
                .hasValueSatisfying(wait -> assertThat(wait).isPositive().isLessThanOrEqualTo(window));
        Thread.sleep(600);
        assertThat(limits.acquire(loginId, 2, window)).isEmpty();
    }

    private static User user(String loginId, String email) {
        Instant now = Instant.parse("2026-12-23T00:00:00Z");
        User user = User.register(UserId.of(UUID.randomUUID()), loginId, "hash", new Nickname("느긋한고래4821"), now);
        return email == null ? user : user.withEmail(new VerifiedEmail(new EmailAddress(email), now));
    }
}
