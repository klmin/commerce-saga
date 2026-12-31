package com.klmin.commerce.authservice;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.httpBasic;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.klmin.commerce.authservice.auth.application.port.in.SignUpCommand;
import com.klmin.commerce.authservice.auth.application.port.in.SignUpUseCase;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import jakarta.servlet.http.Cookie;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.web.util.UriComponentsBuilder;
import org.testcontainers.junit.jupiter.Testcontainers;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * SAS 인가 코드 흐름을 실제 저장소(Postgres + Redis)로 끝까지 확인한다 (후속 5-1, ADR 0017).
 * Gateway(BFF)가 할 일을 테스트가 대신한다: 인가 요청(PKCE) → 로그인 화면 → 폼 로그인 → 인가 코드 → 토큰 교환 → refresh.
 */
// AuthIntegrationTest 와 같은 설정이라 스프링 컨텍스트(컨테이너 포함)를 같이 쓴다
@SpringBootTest(
        properties = {
            "auth.cookie.secure=false",
            "outbox.relay.fixed-delay=1h",
            "auth.jwt.dev-key-file=",
            // 이메일 인증은 EmailVerificationIntegrationTest 에서 본다
            "auth.email-verification.enabled=false"
        })
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@Testcontainers(disabledWithoutDocker = true)
class OAuthFlowIntegrationTest {

    static final String ISSUER = "http://localhost:5175";
    static final String CLIENT = "gateway-web";
    static final String REDIRECT = "http://localhost:5173/login/oauth2/code/gateway-web";
    static final String SESSION = "AUTH_SESSION";
    static final String CHART_REDIRECT = "https://chart.klmin.dev/api/auth/callback";
    static final String CHART_HOME = "https://chart.klmin.dev/";
    private static final JsonMapper JSON = JsonMapper.builder().build();

    @Autowired
    MockMvc mvc;

    @Autowired
    SignUpUseCase signUp;

    @Autowired
    JdbcClient jdbc;

    private String loginId;
    private UUID userId;

    @BeforeEach
    void setUp() {
        loginId = "o" + UUID.randomUUID().toString().replace("-", "").substring(0, 12);
        userId = signUp.signUp(new SignUpCommand(loginId, "password1", null, null));
    }

    @Test
    void discovery_는_설정한_issuer_와_OIDC_로그아웃_주소를_알린다() throws Exception {
        JsonNode doc = json(mvc.perform(get("/.well-known/openid-configuration"))
                .andExpect(status().isOk())
                .andReturn());
        assertThat(doc.get("issuer").asString()).isEqualTo(ISSUER);
        assertThat(doc.get("authorization_endpoint").asString()).isEqualTo(ISSUER + "/oauth2/authorize");
        assertThat(doc.get("jwks_uri").asString()).isEqualTo(ISSUER + "/oauth2/jwks");
        assertThat(doc.get("end_session_endpoint").asString()).isEqualTo(ISSUER + "/connect/logout");
    }

    @Test
    void 로그인하지_않은_브라우저의_인가_요청은_로그인_화면으로() throws Exception {
        Pkce pkce = new Pkce();
        MvcResult result =
                mvc.perform(authorize(pkce)).andExpect(status().isFound()).andReturn();
        assertThat(location(result)).isEqualTo("/signin");
    }

    @Test
    void 인가_코드_흐름으로_받은_토큰의_sub_는_userId_roles_는_역할_iss_는_issuer() throws Exception {
        Tokens tokens = loginAndExchange();

        Jwt access = decode(tokens.accessToken());
        assertThat(access.getSubject()).isEqualTo(userId.toString());
        assertThat(access.getClaimAsStringList("roles")).containsExactly("USER");
        assertThat(access.getClaimAsString("iss")).isEqualTo(ISSUER);
        assertThat(access.getExpiresAt()).isBefore(access.getIssuedAt().plusSeconds(15 * 60 + 1));

        Jwt id = decode(tokens.idToken());
        assertThat(id.getSubject()).isEqualTo(userId.toString());
        assertThat(id.getAudience()).containsExactly(CLIENT);
        // 화면에 보일 로그인 아이디는 ID token 에만
        assertThat(id.getClaimAsString("preferred_username")).isEqualTo(loginId);
        assertThat(id.getClaimAsString("nickname"))
                .isEqualTo(jdbc.sql("select nickname from users where id = ?")
                        .param(userId)
                        .query(String.class)
                        .single());
        assertThat(access.hasClaim("nickname")).isFalse();
        assertThat(access.hasClaim("preferred_username")).isFalse();
        // SSO 세션 식별자: 세션 id 의 SHA-256 base64url (ADR 0034). 쿠키 값(세션 id)은 아니다
        assertThat(id.getClaimAsString("sid")).hasSize(43).doesNotContain("=", "+", "/");
        // access token 에도 같은 sid: Gateway 가 로그아웃한 로그인의 Bearer 토큰을 거절한다 (ADR 0038)
        assertThat(access.getClaimAsString("sid")).isEqualTo(id.getClaimAsString("sid"));
        assertThat(tokens.refreshToken()).isNotBlank();
    }

    @Test
    void refresh_는_새_refresh_token_으로_바꾸고_역할_변경을_반영하며_만료는_늘리지_않는다() throws Exception {
        Tokens first = loginAndExchange();
        java.time.Instant loginExpiry = refreshExpiry();
        jdbc.sql("insert into user_roles (user_id, role) values (?, 'ADMIN')")
                .param(userId)
                .update();

        JsonNode refreshed = json(mvc.perform(refresh(first.refreshToken()))
                .andExpect(status().isOk())
                .andReturn());
        // 회전한다 (ADR 0031)
        String second = refreshed.get("refresh_token").asString();
        assertThat(second).isNotBlank().isNotEqualTo(first.refreshToken());
        assertThat(decode(refreshed.get("access_token").asString()).getClaimAsStringList("roles"))
                .containsExactly("ADMIN", "USER");
        // 로그인부터 refresh-token-ttl 이 절대 상한: 새 토큰도 처음 토큰과 같은 때 끝난다
        assertThat(refreshExpiry()).isEqualTo(loginExpiry);

        JsonNode third =
                json(mvc.perform(refresh(second)).andExpect(status().isOk()).andReturn());
        assertThat(third.get("refresh_token").asString()).isNotEqualTo(second);
        assertThat(refreshExpiry()).isEqualTo(loginExpiry);
    }

    @Test
    void 이미_바뀐_refresh_token_이_다시_오면_그_로그인의_토큰을_모두_끊는다() throws Exception {
        Tokens stolen = loginAndExchange();
        Tokens otherDevice = loginAndExchange();
        String current = json(mvc.perform(refresh(stolen.refreshToken()))
                        .andExpect(status().isOk())
                        .andReturn())
                .get("refresh_token")
                .asString();

        // 탈취한 옛 토큰으로 갱신 → 거절, 그 인가 기록이 지워져 정상 사용자의 최신 토큰도 더 쓸 수 없다
        mvc.perform(refresh(stolen.refreshToken())).andExpect(status().isBadRequest());
        mvc.perform(refresh(current)).andExpect(status().isBadRequest());
        // 다른 로그인(기기)은 그대로
        mvc.perform(refresh(otherDevice.refreshToken())).andExpect(status().isOk());
    }

    @Test
    void 모르는_refresh_token_은_거절만_하고_다른_기록을_건드리지_않는다() throws Exception {
        Tokens tokens = loginAndExchange();
        mvc.perform(refresh("not-a-token")).andExpect(status().isBadRequest());
        mvc.perform(refresh(tokens.refreshToken())).andExpect(status().isOk());
    }

    @Test
    void userinfo_는_토큰을_만든_뒤_바꾼_닉네임을_바로_주고_정지된_사용자는_401() throws Exception {
        Tokens tokens = loginAndExchange();
        jdbc.sql("update users set nickname = '새이름' where id = ?").param(userId).update();

        JsonNode info =
                json(mvc.perform(userInfo(tokens)).andExpect(status().isOk()).andReturn());
        assertThat(info.get("sub").asString()).isEqualTo(userId.toString());
        assertThat(info.get("nickname").asString()).isEqualTo("새이름");
        assertThat(info.get("preferred_username").asString()).isEqualTo(loginId);
        assertThat(info.size()).isEqualTo(3);

        jdbc.sql("update users set status = 'SUSPENDED' where id = ?")
                .param(userId)
                .update();
        mvc.perform(userInfo(tokens)).andExpect(status().isUnauthorized());
    }

    @Test
    void 회원_이름은_ADMIN_토큰으로만_읽고_없는_회원은_빠진다() throws Exception {
        String nickname = jdbc.sql("select nickname from users where id = ?")
                .param(userId)
                .query(String.class)
                .single();
        String path = "/admin/users?ids=" + userId + "," + java.util.UUID.randomUUID();
        mvc.perform(get(path)).andExpect(status().isUnauthorized());
        mvc.perform(get(path)
                        .header(
                                HttpHeaders.AUTHORIZATION,
                                "Bearer " + loginAndExchange().accessToken()))
                .andExpect(status().isForbidden());

        jdbc.sql("insert into user_roles (user_id, role) values (?, 'ADMIN')")
                .param(userId)
                .update();
        String admin = "Bearer " + loginAndExchange().accessToken();
        JsonNode names = json(mvc.perform(get(path).header(HttpHeaders.AUTHORIZATION, admin))
                .andExpect(status().isOk())
                .andReturn());
        assertThat(names.size()).isEqualTo(1);
        JsonNode member = names.get(userId.toString());
        assertThat(member.get("loginId").asString()).isEqualTo(loginId);
        assertThat(member.get("nickname").asString()).isEqualTo(nickname);
        assertThat(member.size()).as("이메일 등 다른 정보는 주지 않는다").isEqualTo(2);

        String tooMany = java.util.stream.Stream.generate(
                        () -> java.util.UUID.randomUUID().toString())
                .limit(101)
                .collect(java.util.stream.Collectors.joining(","));
        mvc.perform(get("/admin/users?ids=" + tooMany).header(HttpHeaders.AUTHORIZATION, admin))
                .andExpect(status().isBadRequest());
    }

    @Test
    void 관리자_권한은_최고_관리자만_주고_빼며_다음_갱신부터_반영되고_기록이_남는다() throws Exception {
        String roles = "/admin/users/roles";
        Tokens member = loginAndExchange();
        String actorId = signUp.signUp(new SignUpCommand("s" + loginId.substring(1), "password1", null, null))
                .toString();
        String target = roles + "/" + actorId + "/admin";

        grantInDb("ADMIN");
        String admin = "Bearer " + loginAndExchange().accessToken();
        for (MockHttpServletRequestBuilder request :
                List.of(get(roles), get(roles + "/changes"), put(target), delete(target))) {
            mvc.perform(request.header(HttpHeaders.AUTHORIZATION, admin)).andExpect(status().isForbidden());
        }

        grantInDb("SUPER_ADMIN");
        String owner = "Bearer " + loginAndExchange().accessToken();
        // 밑줄이 like 의 아무 글자로 읽히지 않는다
        assertThat(json(mvc.perform(get(roles).param("keyword", "s_").header(HttpHeaders.AUTHORIZATION, owner))
                                .andExpect(status().isOk())
                                .andReturn())
                        .get("items")
                        .size())
                .isZero();
        JsonNode found = json(mvc.perform(get(roles)
                        .param("keyword", "S" + loginId.substring(1))
                        .header(HttpHeaders.AUTHORIZATION, owner))
                .andExpect(status().isOk())
                .andReturn());
        assertThat(found.get("items").size()).isEqualTo(1);
        assertThat(found.get("items").get(0).size()).as("이메일 등 다른 정보는 주지 않는다").isEqualTo(5);
        assertThat(found.get("items").get(0).get("admin").asBoolean()).isFalse();

        // 두 번 줘도 기록은 하나
        mvc.perform(put(target).header(HttpHeaders.AUTHORIZATION, owner)).andExpect(status().isNoContent());
        mvc.perform(put(target).header(HttpHeaders.AUTHORIZATION, owner)).andExpect(status().isNoContent());
        assertThat(adminLoginIds(owner)).contains("s" + loginId.substring(1), loginId);
        mvc.perform(delete(target).header(HttpHeaders.AUTHORIZATION, owner)).andExpect(status().isNoContent());
        assertThat(adminLoginIds(owner)).contains(loginId).doesNotContain("s" + loginId.substring(1));

        JsonNode changes = json(mvc.perform(get(roles + "/changes").header(HttpHeaders.AUTHORIZATION, owner))
                        .andExpect(status().isOk())
                        .andReturn())
                .get("items");
        assertThat(changes.get(0).get("granted").asBoolean()).isFalse();
        assertThat(changes.get(1).get("granted").asBoolean()).isTrue();
        assertThat(changes.get(1).get("changedBy").asString()).isEqualTo(loginId);
        assertThat(jdbc.sql("select count(*) from user_role_changes where user_id = ?::uuid")
                        .param(actorId)
                        .query(Long.class)
                        .single())
                .isEqualTo(2);

        // 최고 관리자(자기 자신 포함)의 권한은 뺄 수 없다. 없는 회원은 404
        mvc.perform(delete(roles + "/" + userId + "/admin").header(HttpHeaders.AUTHORIZATION, owner))
                .andExpect(status().isBadRequest());
        mvc.perform(put(roles + "/" + UUID.randomUUID() + "/admin").header(HttpHeaders.AUTHORIZATION, owner))
                .andExpect(status().isNotFound());

        // 이미 받은 토큰은 끝날 때까지 옛 역할 그대로고, 갱신한 토큰부터 바뀐다
        assertThat(decode(member.accessToken()).getClaimAsStringList("roles")).containsExactly("USER");
        jdbc.sql("delete from user_roles where user_id = ? and role = 'SUPER_ADMIN'")
                .param(userId)
                .update();
        mvc.perform(get(roles).header(HttpHeaders.AUTHORIZATION, owner)).andExpect(status().isOk());
        String refreshed = json(mvc.perform(refresh(member.refreshToken()))
                        .andExpect(status().isOk())
                        .andReturn())
                .get("access_token")
                .asString();
        assertThat(decode(refreshed).getClaimAsStringList("roles")).containsExactly("ADMIN", "USER");
        mvc.perform(get(roles).header(HttpHeaders.AUTHORIZATION, "Bearer " + refreshed))
                .andExpect(status().isForbidden());
    }

    private void grantInDb(String role) {
        jdbc.sql("insert into user_roles (user_id, role) values (?, ?)")
                .param(userId)
                .param(role)
                .update();
    }

    private List<String> adminLoginIds(String bearer) throws Exception {
        List<String> ids = new java.util.ArrayList<>();
        json(mvc.perform(get("/admin/users/roles").header(HttpHeaders.AUTHORIZATION, bearer))
                        .andExpect(status().isOk())
                        .andReturn())
                .get("items")
                .forEach(item -> ids.add(item.get("loginId").asString()));
        return ids;
    }

    @Test
    void 리뷰_옆에_보일_닉네임은_로그인_없이_읽고_다른_정보는_주지_않는다() throws Exception {
        String nickname = jdbc.sql("select nickname from users where id = ?")
                .param(userId)
                .query(String.class)
                .single();
        JsonNode names = json(mvc.perform(get("/users/nicknames?ids=" + userId))
                .andExpect(status().isOk())
                .andReturn());
        assertThat(names.size()).isEqualTo(1);
        assertThat(names.get(userId.toString()).asString()).isEqualTo(nickname);
    }

    private static MockHttpServletRequestBuilder userInfo(Tokens tokens) {
        return get("/userinfo").header(HttpHeaders.AUTHORIZATION, "Bearer " + tokens.accessToken());
    }

    @Test
    void 정지된_사용자는_refresh_가_거절된다() throws Exception {
        Tokens tokens = loginAndExchange();
        jdbc.sql("update users set status = 'SUSPENDED' where id = ?")
                .param(userId)
                .update();

        mvc.perform(refresh(tokens.refreshToken())).andExpect(status().isBadRequest());
    }

    @Test
    void 틀린_비밀번호는_signin_error_로_다섯_번이면_잠겨_맞는_비밀번호도_locked() throws Exception {
        for (int i = 0; i < 5; i++) {
            Browser browser = new Browser();
            MvcResult failed = browser.submitLogin(loginId, "wrong-pass");
            assertThat(location(failed)).isEqualTo("/signin?error");
        }
        Browser browser = new Browser();
        assertThat(location(browser.submitLogin(loginId, "password1"))).isEqualTo("/signin?error=locked");
    }

    @Test
    void 다른_IP_에서_틀려_잠겨도_내_IP_의_로그인은_막히지_않는다() throws Exception {
        for (int i = 0; i < 5; i++) {
            Browser attacker = new Browser("198.51.100.7");
            assertThat(location(attacker.submitLogin(loginId, "wrong-pass"))).isEqualTo("/signin?error");
        }
        assertThat(location(new Browser("198.51.100.7").submitLogin(loginId, "password1")))
                .isEqualTo("/signin?error=locked");
        // 앞단(믿는 프록시 127.0.0.1)이 붙인 X-Forwarded-For 맨 오른쪽이 클라이언트다. 맨 왼쪽은 위조할 수 있어 보지 않는다
        assertThat(location(new Browser("198.51.100.7, 203.0.113.1").submitLogin(loginId, "password1")))
                .doesNotContain("error");
    }

    @Test
    void CSRF_토큰_없는_로그인_POST_는_403() throws Exception {
        mvc.perform(post("/login").param("username", loginId).param("password", "password1"))
                .andExpect(status().isForbidden());
    }

    @Test
    void csrf_는_세션의_토큰을_본문으로_주고_쿠키로_내보내지_않는다() throws Exception {
        MvcResult result = mvc.perform(get("/csrf")).andExpect(status().isOk()).andReturn();
        JsonNode body = json(result);
        assertThat(body.get("parameterName").asString()).isEqualTo("_csrf");
        assertThat(body.get("token").asString()).isNotBlank();
        assertThat(result.getResponse().getCookie("XSRF-TOKEN")).isNull();
        assertThat(result.getResponse().getHeader(HttpHeaders.CACHE_CONTROL)).contains("no-store");
    }

    @Test
    void SSO_로그아웃은_세션을_끝내고_인가_기록을_지워_refresh_도_막는다() throws Exception {
        Browser browser = new Browser();
        Tokens tokens = browser.loginAndExchange(loginId, "password1");
        assertThat(authorizations()).isPositive();

        // GET 은 쿼리 문자열로 (Gateway 의 RP-initiated logout 이 브라우저를 이 주소로 보낸다)
        MvcResult logout = browser.perform(get(UriComponentsBuilder.fromPath("/connect/logout")
                .queryParam("id_token_hint", tokens.idToken())
                .queryParam("post_logout_redirect_uri", "http://localhost:5173/")
                .queryParam("state", "s1")
                .encode()
                .build()
                .toUri()));
        assertThat(logout.getResponse().getStatus()).isEqualTo(302);
        assertThat(location(logout)).isEqualTo("http://localhost:5173/?state=s1");

        assertThat(authorizations()).isZero();
        mvc.perform(refresh(tokens.refreshToken())).andExpect(status().isBadRequest());
        // 같은 브라우저가 다시 인가 요청을 하면 로그인 화면이 나온다 (SSO 세션이 끝났다)
        MvcResult again = browser.perform(authorize(new Pkce()));
        assertThat(location(again)).isEqualTo("/signin");
    }

    @Test
    void 가입_폼은_회원을_만들고_바로_로그인해_저장된_인가_요청을_이어간다() throws Exception {
        Browser browser = new Browser();
        Pkce pkce = new Pkce();
        browser.perform(authorize(pkce));
        String csrf = browser.csrfToken();
        String newLoginId = "n" + UUID.randomUUID().toString().replace("-", "").substring(0, 12);

        MvcResult signedUp = browser.perform(post("/signup")
                .param("loginId", newLoginId)
                .param("password", "password1")
                .param("_csrf", csrf));
        assertThat(location(signedUp)).startsWith("/oauth2/authorize?");
        UUID newUserId = jdbc.sql("select id from users where login_id = ?")
                .param(newLoginId)
                .query(UUID.class)
                .single();
        assertThat(jdbc.sql("select count(*) from outbox where aggregateid = ?")
                        .param(newUserId.toString())
                        .query(Long.class)
                        .single())
                .isEqualTo(1);

        MvcResult code = browser.perform(get(URI.create(location(signedUp))).accept(MediaType.TEXT_HTML));
        assertThat(location(code)).startsWith(REDIRECT + "?code=");
    }

    @Test
    void 가입_폼의_중복_아이디는_register_error_로() throws Exception {
        Browser browser = new Browser();
        String csrf = browser.csrfToken();
        MvcResult result = browser.perform(post("/signup")
                .param("loginId", loginId)
                .param("password", "password1")
                .param("_csrf", csrf));
        assertThat(location(result)).isEqualTo("register?error=duplicate");
    }

    @Test
    void 화면의_JSON_가입은_저장된_인가_요청의_주소를_주고_거절하면_이유를_type_으로_알린다() throws Exception {
        Browser browser = new Browser();
        browser.perform(authorize(new Pkce()));
        String csrf = browser.csrfToken();

        MvcResult duplicate = browser.perform(signUpJson(csrf, loginId));
        assertThat(duplicate.getResponse().getStatus()).isEqualTo(409);
        assertThat(duplicate.getResponse().getContentAsString())
                .contains("\"type\":\"urn:commerce-saga:problem:duplicate-login-id\"");
        assertThat(browser.perform(signUpJson(csrf, "Not Valid!")).getResponse().getStatus())
                .isEqualTo(400);
        assertThat(browser.perform(signUpJson("forged", "n" + loginId))
                        .getResponse()
                        .getStatus())
                .isEqualTo(403);

        // 거절된 뒤에도 같은 화면(같은 CSRF 토큰·저장된 인가 요청)에서 그대로 이어진다
        String newLoginId = "n" + UUID.randomUUID().toString().replace("-", "").substring(0, 12);
        MvcResult signedUp = browser.perform(signUpJson(csrf, newLoginId));
        assertThat(signedUp.getResponse().getStatus()).isEqualTo(200);
        assertThat(signedUp.getResponse().getContentAsString()).contains("\"redirectTo\":\"/oauth2/authorize?");
        assertThat(browser.perform(get("/sessions")).getResponse().getStatus()).isEqualTo(200);
    }

    private static MockHttpServletRequestBuilder signUpJson(String csrf, String loginId) {
        return post("/signup")
                .header("X-CSRF-TOKEN", csrf)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"loginId\":\"" + loginId + "\",\"password\":\"password1\"}");
    }

    @Test
    void Gateway_키가_아닌_키로_서명한_client_assertion_이나_시크릿으로는_토큰을_받을_수_없다() throws Exception {
        mvc.perform(post("/oauth2/token")
                        .with(ClientAssertions.forgedClientAssertion(CLIENT, ISSUER))
                        .param("grant_type", "refresh_token")
                        .param("refresh_token", "x"))
                .andExpect(status().isUnauthorized());
        // 공유 시크릿(client_secret_basic)은 더 받지 않는다 (ADR 0033)
        mvc.perform(post("/oauth2/token")
                        .with(httpBasic(CLIENT, "test-web-secret"))
                        .param("grant_type", "refresh_token")
                        .param("refresh_token", "x"))
                .andExpect(status().isUnauthorized());
        // aud 가 SAS issuer 가 아니면(내부 토큰 주소 등) 거절
        mvc.perform(post("/oauth2/token")
                        .with(ClientAssertions.clientAssertion(CLIENT, "http://auth-service:8086/oauth2/token"))
                        .param("grant_type", "refresh_token")
                        .param("refresh_token", "x"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void 스크립트용_공개_클라이언트는_시크릿_없이_PKCE_로_사용자_토큰을_받고_refresh_는_없다() throws Exception {
        String redirect = "http://127.0.0.1/scripts/callback";
        Browser browser = new Browser();
        Pkce pkce = new Pkce();
        URI authorize = UriComponentsBuilder.fromPath("/oauth2/authorize")
                .queryParam("response_type", "code")
                .queryParam("client_id", "scripts")
                .queryParam("redirect_uri", redirect)
                .queryParam("scope", "openid")
                .queryParam("state", "s")
                .queryParam("code_challenge", pkce.challenge())
                .queryParam("code_challenge_method", "S256")
                .encode()
                .build()
                .toUri();
        assertThat(location(browser.perform(get(authorize).accept(MediaType.TEXT_HTML))))
                .isEqualTo("/signin");
        String saved = location(browser.submitLogin(loginId, "password1"));
        String callback = location(browser.perform(get(URI.create(saved)).accept(MediaType.TEXT_HTML)));
        assertThat(callback).startsWith(redirect + "?code=");
        String code = UriComponentsBuilder.fromUriString(callback)
                .build()
                .getQueryParams()
                .getFirst("code");

        // PKCE 없이(verifier 틀림) 바꾸면 거절
        mvc.perform(post("/oauth2/token")
                        .param("client_id", "scripts")
                        .param("grant_type", "authorization_code")
                        .param("code", java.net.URLDecoder.decode(code, StandardCharsets.UTF_8))
                        .param("redirect_uri", redirect)
                        .param("code_verifier", "wrong-verifier-" + UUID.randomUUID()))
                .andExpect(status().isBadRequest());
        // 위에서 코드를 한 번 썼으니 새로 받는다
        String saved2 = location(browser.perform(get(authorize).accept(MediaType.TEXT_HTML)));
        String code2 = UriComponentsBuilder.fromUriString(saved2)
                .build()
                .getQueryParams()
                .getFirst("code");
        JsonNode token = json(mvc.perform(post("/oauth2/token")
                        .param("client_id", "scripts")
                        .param("grant_type", "authorization_code")
                        .param("code", java.net.URLDecoder.decode(code2, StandardCharsets.UTF_8))
                        .param("redirect_uri", redirect)
                        .param("code_verifier", pkce.verifier()))
                .andExpect(status().isOk())
                .andReturn());

        Jwt access = decode(token.get("access_token").asString());
        assertThat(access.getSubject()).isEqualTo(userId.toString());
        assertThat(access.getClaimAsStringList("roles")).containsExactly("USER");
        // Bearer 로 쓰는 토큰도 기기의 sid 를 갖는다: 그 기기를 로그아웃하면 Gateway 가 거절한다 (ADR 0038)
        assertThat(access.getClaimAsString("sid"))
                .hasSize(43)
                .isEqualTo(decode(token.get("id_token").asString()).getClaimAsString("sid"));
        assertThat(token.has("refresh_token")).isFalse();
    }

    @Test
    void 기기_목록은_이_브라우저를_지금_기기로_보이고_다른_기기를_로그아웃하면_그_기기의_refresh_만_막힌다() throws Exception {
        Browser laptop = new Browser();
        Tokens laptopTokens = laptop.loginAndExchange(loginId, "password1");
        Browser phone = new Browser();
        Tokens phoneTokens = phone.loginAndExchange(loginId, "password1");

        JsonNode devices = json(laptop.perform(get("/sessions").accept(MediaType.APPLICATION_JSON)));
        assertThat(devices.size()).isEqualTo(2);
        assertThat(devices.get(0).get("current").asBoolean()).isTrue();
        String phoneId = devices.get(1).get("id").asString();
        assertThat(devices.get(1).get("current").asBoolean()).isFalse();

        // CSRF 토큰(헤더) 없이 지우면 403
        assertThat(laptop.perform(delete("/sessions/" + phoneId)).getResponse().getStatus())
                .isEqualTo(403);
        MvcResult deleted = laptop.perform(delete("/sessions/" + phoneId).header("X-CSRF-TOKEN", laptop.csrfToken()));
        assertThat(deleted.getResponse().getStatus()).isEqualTo(204);

        mvc.perform(refresh(phoneTokens.refreshToken())).andExpect(status().isBadRequest());
        mvc.perform(refresh(laptopTokens.refreshToken())).andExpect(status().isOk());
        // 로그아웃된 기기의 SSO 세션도 끝났다: 인가 요청이 로그인 화면으로
        assertThat(location(phone.perform(authorize(new Pkce())))).isEqualTo("/signin");
        assertThat(json(laptop.perform(get("/sessions"))).size()).isEqualTo(1);
        // 그 기기의 Gateway 세션도 끝나게 두 클라이언트에 그 기기의 sid 로 알렸다 (ADR 0034)
        String phoneSid = decode(phoneTokens.idToken()).getClaimAsString("sid");
        assertThat(phoneSid).isNotEqualTo(decode(laptopTokens.idToken()).getClaimAsString("sid"));
        assertThat(logoutsOfThisUser())
                .containsExactlyInAnyOrder(
                        "gateway-web " + phoneSid, "gateway-admin " + phoneSid, "chartline " + phoneSid);
    }

    @Test
    void 지금_기기는_기기_API_로_지우지_않고_없는_기기는_404() throws Exception {
        Browser mine = new Browser();
        mine.loginAndExchange(loginId, "password1");
        String current = json(mine.perform(get("/sessions"))).get(0).get("id").asString();

        String csrf = mine.csrfToken();
        assertThat(mine.perform(delete("/sessions/" + current).header("X-CSRF-TOKEN", csrf))
                        .getResponse()
                        .getStatus())
                .isEqualTo(400);
        assertThat(mine.perform(delete("/sessions/" + UUID.randomUUID()).header("X-CSRF-TOKEN", csrf))
                        .getResponse()
                        .getStatus())
                .isEqualTo(404);
    }

    @Test
    void 다른_기기_모두_로그아웃은_지금_기기만_남긴다() throws Exception {
        Browser mine = new Browser();
        Tokens mineTokens = mine.loginAndExchange(loginId, "password1");
        Tokens other1 = new Browser().loginAndExchange(loginId, "password1");
        Tokens other2 = new Browser().loginAndExchange(loginId, "password1");

        assertThat(mine.perform(delete("/sessions").header("X-CSRF-TOKEN", mine.csrfToken()))
                        .getResponse()
                        .getStatus())
                .isEqualTo(204);

        mvc.perform(refresh(other1.refreshToken())).andExpect(status().isBadRequest());
        mvc.perform(refresh(other2.refreshToken())).andExpect(status().isBadRequest());
        mvc.perform(refresh(mineTokens.refreshToken())).andExpect(status().isOk());
        String sid1 = decode(other1.idToken()).getClaimAsString("sid");
        String sid2 = decode(other2.idToken()).getClaimAsString("sid");
        assertThat(logoutsOfThisUser())
                .containsExactlyInAnyOrder(
                        "gateway-web " + sid1,
                        "gateway-admin " + sid1,
                        "chartline " + sid1,
                        "gateway-web " + sid2,
                        "gateway-admin " + sid2,
                        "chartline " + sid2);
    }

    @Test
    void 인증_화면에_바로_온_브라우저는_로그인_안_했으면_로그인_화면_했으면_역할_화면으로() throws Exception {
        Browser browser = new Browser();
        assertThat(location(browser.perform(get("/login").accept(MediaType.TEXT_HTML))))
                .isEqualTo("/signin");
        // GET /login 을 저장하지 않아 로그인 뒤에는 역할 화면으로 바로 (GET /login 으로 되돌아오지 않는다)
        assertThat(location(browser.submitLogin(loginId, "password1")))
                .isEqualTo("http://localhost:5173/oauth2/authorization/auto");
        // 이미 로그인한 브라우저는 로그인 창 대신 역할 화면으로
        assertThat(location(browser.perform(get("/login").accept(MediaType.TEXT_HTML))))
                .isEqualTo("http://localhost:5173/oauth2/authorization/auto");

        jdbc.sql("insert into user_roles (user_id, role) values (?, 'ADMIN')")
                .param(userId)
                .update();
        Browser admin = new Browser();
        admin.submitLogin(loginId, "password1");
        assertThat(location(admin.perform(get("/login").accept(MediaType.TEXT_HTML))))
                .isEqualTo("http://localhost:5174/");
    }

    @Test
    void 인증_화면에_바로_온_브라우저는_진행_중인_인가_요청을_덮지_않는다() throws Exception {
        Browser browser = new Browser();
        assertThat(location(browser.perform(authorize(new Pkce())))).isEqualTo("/signin");
        browser.perform(get("/login").accept(MediaType.TEXT_HTML));
        assertThat(location(browser.submitLogin(loginId, "password1"))).startsWith("http://localhost/oauth2/authorize");
    }

    @Test
    void 로그인하지_않은_기기_API_는_401_이고_기기_화면_주소는_로그인을_거쳐_돌아온다() throws Exception {
        mvc.perform(get("/sessions").accept(MediaType.APPLICATION_JSON)).andExpect(status().isUnauthorized());

        Browser browser = new Browser();
        assertThat(location(browser.perform(get("/sessions/login").accept(MediaType.TEXT_HTML))))
                .isEqualTo("/signin");
        String back = location(browser.submitLogin(loginId, "password1"));
        assertThat(back).startsWith("http://localhost/sessions/login");
        assertThat(location(browser.perform(get(URI.create(back)).accept(MediaType.TEXT_HTML))))
                .isEqualTo("/devices");
    }

    @Test
    void SSO_로그아웃은_이_기기의_인가_기록만_지운다() throws Exception {
        Browser laptop = new Browser();
        Tokens laptopTokens = laptop.loginAndExchange(loginId, "password1");
        Tokens phoneTokens = new Browser().loginAndExchange(loginId, "password1");

        laptop.perform(get(UriComponentsBuilder.fromPath("/connect/logout")
                .queryParam("id_token_hint", laptopTokens.idToken())
                .queryParam("post_logout_redirect_uri", "http://localhost:5173/")
                .encode()
                .build()
                .toUri()));

        mvc.perform(refresh(laptopTokens.refreshToken())).andExpect(status().isBadRequest());
        mvc.perform(refresh(phoneTokens.refreshToken())).andExpect(status().isOk());
        // 우리가 넣은 sid 로도 SAS 가 id_token_hint 를 받았고(위 로그아웃이 됐다), 같은 브라우저의 다른 화면도 끝내게 알렸다
        String laptopSid = decode(laptopTokens.idToken()).getClaimAsString("sid");
        assertThat(logoutsOfThisUser())
                .containsExactlyInAnyOrder(
                        "gateway-web " + laptopSid, "gateway-admin " + laptopSid, "chartline " + laptopSid);
    }

    /** 같은 계정을 쓰는 다른 서비스 (ADR 0070) */
    @Test
    void 쇼핑몰에_로그인한_브라우저는_차트라인에_바로_로그인되고_토큰에_roles_가_없으며_로그아웃은_모두에_알린다() throws Exception {
        Browser browser = new Browser();
        browser.loginAndExchange(loginId, "password1");
        Tokens tokens = browser.signIn("chartline", CHART_REDIRECT);

        Jwt id = decode(tokens.idToken());
        assertThat(id.getSubject()).isEqualTo(userId.toString());
        assertThat(id.getAudience()).containsExactly("chartline");
        assertThat(id.hasClaim("roles")).isFalse();
        Jwt access = decode(tokens.accessToken());
        // 쇼핑몰 API 는 이 aud 를 거절한다 (ADR 0069)
        assertThat(access.getAudience()).containsExactly("chartline");
        assertThat(access.hasClaim("roles")).isFalse();

        MvcResult logout = browser.perform(get(UriComponentsBuilder.fromPath("/connect/logout")
                .queryParam("id_token_hint", tokens.idToken())
                .queryParam("post_logout_redirect_uri", "https://chart.klmin.dev/")
                .encode()
                .build()
                .toUri()));
        assertThat(location(logout)).isEqualTo("https://chart.klmin.dev/");
        String sid = id.getClaimAsString("sid");
        assertThat(logoutsOfThisUser())
                .containsExactlyInAnyOrder("gateway-web " + sid, "gateway-admin " + sid, "chartline " + sid);
    }

    @Test
    void refresh_로_받은_ID_token_access_token_도_로그인_때와_같은_sid_다() throws Exception {
        Tokens tokens = loginAndExchange();
        JsonNode refreshed = json(mvc.perform(refresh(tokens.refreshToken()))
                .andExpect(status().isOk())
                .andReturn());
        String sid = decode(tokens.idToken()).getClaimAsString("sid");
        assertThat(decode(refreshed.get("id_token").asString()).getClaimAsString("sid"))
                .isEqualTo(sid);
        assertThat(decode(refreshed.get("access_token").asString()).getClaimAsString("sid"))
                .isEqualTo(sid);
    }

    // ---- SSO 세션이 id_token_hint 의 로그인과 다른 로그아웃 (ADR 0071) ----

    @Test
    void SSO_세션이_끝난_뒤의_로그아웃도_그_로그인의_인가_기록을_지우고_모두에_알린다() throws Exception {
        Browser browser = new Browser();
        Tokens shop = browser.loginAndExchange(loginId, "password1");
        Tokens chart = browser.signIn("chartline", CHART_REDIRECT);
        browser.forgetSession();

        assertThat(location(browser.perform(chartLogout(chart.idToken())))).isEqualTo(CHART_HOME);

        assertThat(authorizations()).isZero();
        mvc.perform(refresh(shop.refreshToken())).andExpect(status().isBadRequest());
        assertThat(logoutsOfThisUser()).containsExactlyInAnyOrderElementsOf(everyClient(shop));
    }

    @Test
    void 다시_로그인한_뒤_옛_ID_token_으로_로그아웃하면_옛_로그인과_지금_로그인을_모두_끝낸다() throws Exception {
        Browser browser = new Browser();
        browser.loginAndExchange(loginId, "password1");
        Tokens old = browser.signIn("chartline", CHART_REDIRECT);
        browser.forgetSession();
        Tokens current = browser.loginAndExchange(loginId, "password1");
        Tokens otherDevice = new Browser().loginAndExchange(loginId, "password1");

        assertThat(location(browser.perform(chartLogout(old.idToken())))).isEqualTo(CHART_HOME);

        mvc.perform(refresh(current.refreshToken())).andExpect(status().isBadRequest());
        assertThat(location(browser.perform(authorize(new Pkce())))).isEqualTo("/signin");
        mvc.perform(refresh(otherDevice.refreshToken())).andExpect(status().isOk());
        List<String> expected = new java.util.ArrayList<>(everyClient(old));
        expected.addAll(everyClient(current));
        assertThat(logoutsOfThisUser()).containsExactlyInAnyOrderElementsOf(expected);
    }

    @Test
    void 인가_기록이_이미_지워진_ID_token_으로도_로그아웃은_돌아갈_주소로_끝난다() throws Exception {
        Browser browser = new Browser();
        browser.loginAndExchange(loginId, "password1");
        Tokens chart = browser.signIn("chartline", CHART_REDIRECT);
        jdbc.sql("delete from oauth2_authorization where principal_name = ?")
                .param(userId.toString())
                .update();

        assertThat(location(browser.perform(chartLogout(chart.idToken())))).isEqualTo(CHART_HOME);
        assertThat(location(browser.perform(authorize(new Pkce())))).isEqualTo("/signin");
    }

    @Test
    void 다른_회원이_로그인한_브라우저에서_옛_ID_token_으로_로그아웃하면_지금_회원은_그대로다() throws Exception {
        Browser browser = new Browser();
        Tokens old = browser.loginAndExchange(loginId, "password1");
        browser.forgetSession();
        String other = "x" + loginId.substring(1);
        signUp.signUp(new SignUpCommand(other, "password1", null, null));
        Tokens current = browser.loginAndExchange(other, "password1");

        assertThat(location(browser.perform(logout(old.idToken(), "http://localhost:5173/"))))
                .isEqualTo("http://localhost:5173/");

        mvc.perform(refresh(old.refreshToken())).andExpect(status().isBadRequest());
        mvc.perform(refresh(current.refreshToken())).andExpect(status().isOk());
        assertThat(location(browser.perform(authorize(new Pkce())))).startsWith(REDIRECT + "?code=");
    }

    @Test
    void 등록하지_않은_주소_고친_토큰_access_token_으로는_로그아웃하지_않고_400() throws Exception {
        Browser browser = new Browser();
        Tokens tokens = browser.loginAndExchange(loginId, "password1");
        String[] parts = tokens.idToken().split("\\.");
        String forged = parts[0] + "." + parts[1] + "." + new StringBuilder(parts[2]).reverse();
        String home = "http://localhost:5173/";

        for (MockHttpServletRequestBuilder request : List.of(
                logout(tokens.idToken(), "https://evil.example/"),
                // 다른 클라이언트에 등록된 주소
                logout(tokens.idToken(), CHART_HOME),
                logout(forged, home),
                logout(tokens.accessToken(), home),
                logout("not-a-token", home))) {
            assertThat(browser.perform(request).getResponse().getStatus()).isEqualTo(400);
        }
        mvc.perform(refresh(tokens.refreshToken())).andExpect(status().isOk());
        assertThat(location(browser.perform(authorize(new Pkce())))).startsWith(REDIRECT + "?code=");
    }

    // ---- helpers ----

    private static MockHttpServletRequestBuilder chartLogout(String idToken) {
        return logout(idToken, CHART_HOME);
    }

    private static MockHttpServletRequestBuilder logout(String idToken, String home) {
        return get(UriComponentsBuilder.fromPath("/connect/logout")
                .queryParam("id_token_hint", idToken)
                .queryParam("post_logout_redirect_uri", home)
                .encode()
                .build()
                .toUri());
    }

    /** 이 로그인이 끝났다는 알림이 클라이언트마다 하나씩 */
    private List<String> everyClient(Tokens login) throws Exception {
        String sid = decode(login.idToken()).getClaimAsString("sid");
        return List.of("gateway-web " + sid, "gateway-admin " + sid, "chartline " + sid);
    }

    /**
     * 이 테스트 사용자에게 온 Back-Channel Logout 을 "클라이언트 sid" 로. logout token 은 auth-service 키로 검증하고
     * OIDC Back-Channel Logout 의 필수 클레임을 확인한다 (ADR 0034)
     */
    private List<String> logoutsOfThisUser() throws Exception {
        List<String> result = new java.util.ArrayList<>();
        for (Map.Entry<String, String> entry : ClientAssertions.logoutTokens()) {
            // typ 가 logout+jwt 라 Spring 의 JWT 디코더(typ JWT 만)가 아니라 Nimbus 로 서명을 확인한다
            SignedJWT jwt = SignedJWT.parse(entry.getValue());
            JWTClaimsSet token = jwt.getJWTClaimsSet();
            if (!userId.toString().equals(token.getSubject())) {
                continue;
            }
            JWKSet keys = JWKSet.parse(mvc.perform(get("/oauth2/jwks"))
                    .andExpect(status().isOk())
                    .andReturn()
                    .getResponse()
                    .getContentAsString());
            RSAKey key = (RSAKey) keys.getKeyByKeyId(jwt.getHeader().getKeyID());
            assertThat(jwt.verify(new com.nimbusds.jose.crypto.RSASSAVerifier(key.toRSAPublicKey())))
                    .isTrue();
            assertThat(jwt.getHeader().getType().getType()).isEqualTo("logout+jwt");
            assertThat(token.getIssuer()).isEqualTo(ISSUER);
            assertThat(token.getAudience()).containsExactly(entry.getKey());
            assertThat(token.getJSONObjectClaim("events"))
                    .containsOnlyKeys("http://schemas.openid.net/event/backchannel-logout");
            assertThat(token.getJWTID()).isNotBlank();
            assertThat(token.getClaims()).doesNotContainKey("nonce");
            result.add(entry.getKey() + " " + token.getStringClaim("sid"));
        }
        return result;
    }

    private Tokens loginAndExchange() throws Exception {
        return new Browser().loginAndExchange(loginId, "password1");
    }

    /** 이 사용자의 (하나뿐인) 인가 기록의 refresh token 만료 */
    private java.time.Instant refreshExpiry() {
        return jdbc.sql("select refresh_token_expires_at from oauth2_authorization where principal_name = ?")
                .param(userId.toString())
                .query(java.time.OffsetDateTime.class)
                .single()
                .toInstant();
    }

    private long authorizations() {
        return jdbc.sql("select count(*) from oauth2_authorization where principal_name = ?")
                .param(userId.toString())
                .query(Long.class)
                .single();
    }

    // SAS 는 GET 인가 요청의 값을 쿼리 문자열에서 읽는다
    static MockHttpServletRequestBuilder authorize(Pkce pkce) {
        return authorize(pkce, CLIENT, REDIRECT);
    }

    static MockHttpServletRequestBuilder authorize(Pkce pkce, String client, String redirect) {
        URI uri = UriComponentsBuilder.fromPath("/oauth2/authorize")
                .queryParam("response_type", "code")
                .queryParam("client_id", client)
                .queryParam("redirect_uri", redirect)
                .queryParam("scope", "openid")
                .queryParam("state", "st-" + UUID.randomUUID())
                .queryParam("code_challenge", pkce.challenge())
                .queryParam("code_challenge_method", "S256")
                .encode()
                .build()
                .toUri();
        return get(uri).accept(MediaType.TEXT_HTML);
    }

    static MockHttpServletRequestBuilder refresh(String refreshToken) {
        return post("/oauth2/token")
                .with(ClientAssertions.clientAssertion(CLIENT, ISSUER))
                .param("grant_type", "refresh_token")
                .param("refresh_token", refreshToken);
    }

    private Jwt decode(String token) throws Exception {
        JWKSet keys = JWKSet.parse(mvc.perform(get("/oauth2/jwks"))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString());
        RSAKey key =
                (RSAKey) keys.getKeyByKeyId(SignedJWT.parse(token).getHeader().getKeyID());
        assertThat(key).isNotNull();
        assertThat(key.isPrivate()).isFalse();
        return NimbusJwtDecoder.withPublicKey(key.toRSAPublicKey()).build().decode(token);
    }

    static String location(MvcResult result) {
        return result.getResponse().getHeader(HttpHeaders.LOCATION);
    }

    static JsonNode json(MvcResult result) throws Exception {
        return JSON.readTree(result.getResponse().getContentAsString(StandardCharsets.UTF_8));
    }

    record Tokens(String accessToken, String refreshToken, String idToken) {}

    record Pkce(String verifier) {
        Pkce() {
            this(UUID.randomUUID() + "-" + UUID.randomUUID());
        }

        String challenge() {
            try {
                byte[] digest =
                        MessageDigest.getInstance("SHA-256").digest(verifier.getBytes(StandardCharsets.US_ASCII));
                return Base64.getUrlEncoder().withoutPadding().encodeToString(digest);
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        }
    }

    /** SSO 세션 쿠키({@code AUTH_SESSION})를 들고 다니는 브라우저 */
    class Browser {

        private Cookie session;
        /** 앞단(연결 주소 127.0.0.1 = 믿는 프록시)이 붙인 X-Forwarded-For. null 이면 앞단 없이 바로 온 요청 */
        private final String forwardedFor;

        Browser() {
            this(null);
        }

        Browser(String forwardedFor) {
            this.forwardedFor = forwardedFor;
        }

        /** SSO 세션이 끝났다(유휴 30분): 쿠키가 있어도 서버에 세션이 없는 것과 같다 */
        void forgetSession() {
            session = null;
        }

        MvcResult perform(MockHttpServletRequestBuilder request) throws Exception {
            if (session != null) {
                request.cookie(session);
            }
            if (forwardedFor != null) {
                request.header("X-Forwarded-For", forwardedFor);
            }
            MvcResult result = mvc.perform(request).andReturn();
            // Spring Session 은 쿠키를 Set-Cookie 헤더로 직접 쓴다 (response.addCookie 가 아님)
            for (String header : result.getResponse().getHeaders(HttpHeaders.SET_COOKIE)) {
                if (header.startsWith(SESSION + "=")) {
                    String value = header.substring(SESSION.length() + 1, header.indexOf(';'));
                    session = value.isEmpty() || header.contains("Max-Age=0") ? null : new Cookie(SESSION, value);
                }
            }
            return result;
        }

        String csrfToken() throws Exception {
            // 인증 화면 SPA 처럼 GET /csrf 의 본문에서 (세션에 둔 토큰)
            return json(perform(get("/csrf"))).get("token").asString();
        }

        MvcResult submitLogin(String id, String password) throws Exception {
            String csrf = csrfToken();
            return perform(post("/login")
                    .param("username", id)
                    .param("password", password)
                    .param("_csrf", csrf));
        }

        Tokens loginAndExchange(String id, String password) throws Exception {
            Pkce pkce = new Pkce();
            assertThat(location(perform(authorize(pkce)))).isEqualTo("/signin");
            MvcResult loggedIn = submitLogin(id, password);
            String saved = location(loggedIn);
            assertThat(saved).startsWith("http://localhost/oauth2/authorize");

            return exchange(get(URI.create(saved)).accept(MediaType.TEXT_HTML), pkce, CLIENT, REDIRECT);
        }

        /** 이미 로그인한 브라우저로 다른 클라이언트에 로그인한다 (SSO) */
        Tokens signIn(String client, String redirect) throws Exception {
            Pkce pkce = new Pkce();
            return exchange(authorize(pkce, client, redirect), pkce, client, redirect);
        }

        private Tokens exchange(MockHttpServletRequestBuilder authorize, Pkce pkce, String client, String redirect)
                throws Exception {
            String callback = location(perform(authorize));
            assertThat(callback).startsWith(redirect + "?code=");
            String code = UriComponentsBuilder.fromUriString(callback)
                    .build()
                    .getQueryParams()
                    .getFirst("code");

            JsonNode token = json(mvc.perform(post("/oauth2/token")
                            .with(ClientAssertions.clientAssertion(client, ISSUER))
                            .param("grant_type", "authorization_code")
                            .param("code", java.net.URLDecoder.decode(code, StandardCharsets.UTF_8))
                            .param("redirect_uri", redirect)
                            .param("code_verifier", pkce.verifier()))
                    .andExpect(status().isOk())
                    .andReturn());
            return new Tokens(
                    token.get("access_token").asString(),
                    token.get("refresh_token").asString(),
                    token.get("id_token").asString());
        }
    }
}
