package com.klmin.commerce.authservice.common.config;

import com.nimbusds.jose.jwk.source.JWKSource;
import com.nimbusds.jose.proc.SecurityContext;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.LockedException;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.factory.PasswordEncoderFactories;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.core.oidc.OidcUserInfo;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.server.authorization.JdbcOAuth2AuthorizationConsentService;
import org.springframework.security.oauth2.server.authorization.JdbcOAuth2AuthorizationService;
import org.springframework.security.oauth2.server.authorization.OAuth2AuthorizationConsentService;
import org.springframework.security.oauth2.server.authorization.OAuth2AuthorizationService;
import org.springframework.security.oauth2.server.authorization.client.JdbcRegisteredClientRepository;
import org.springframework.security.oauth2.server.authorization.client.RegisteredClientRepository;
import org.springframework.security.oauth2.server.authorization.oidc.authentication.OidcUserInfoAuthenticationContext;
import org.springframework.security.oauth2.server.authorization.oidc.web.authentication.OidcLogoutAuthenticationSuccessHandler;
import org.springframework.security.oauth2.server.authorization.settings.AuthorizationServerSettings;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.oauth2.server.resource.authentication.JwtGrantedAuthoritiesConverter;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.ExceptionMappingAuthenticationFailureHandler;
import org.springframework.security.web.authentication.HttpStatusEntryPoint;
import org.springframework.security.web.authentication.LoginUrlAuthenticationEntryPoint;
import org.springframework.security.web.authentication.logout.CompositeLogoutHandler;
import org.springframework.security.web.authentication.logout.LogoutHandler;
import org.springframework.security.web.authentication.logout.SecurityContextLogoutHandler;
import org.springframework.security.web.authentication.session.ChangeSessionIdAuthenticationStrategy;
import org.springframework.security.web.authentication.session.CompositeSessionAuthenticationStrategy;
import org.springframework.security.web.authentication.session.SessionAuthenticationStrategy;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.security.web.util.matcher.AndRequestMatcher;
import org.springframework.security.web.util.matcher.MediaTypeRequestMatcher;
import org.springframework.security.web.util.matcher.NegatedRequestMatcher;
import org.springframework.security.web.util.matcher.OrRequestMatcher;
import org.springframework.security.web.util.matcher.RequestMatcher;
import org.springframework.session.web.http.CookieSerializer;
import org.springframework.session.web.http.DefaultCookieSerializer;

/**
 * OIDC 인가 서버(Spring Authorization Server)와 로그인 화면의 보안 설정 (ADR 0017, 설계 문서 4·7절). 필터 체인 셋 (순서 0·1·3. 2번은 소셜 로그인, {@code SocialLoginConfig}):
 * <ol start="0">
 *   <li><b>관리자 API</b> {@code /admin/**}: access token 의 ADMIN 역할만 (ADR 0049)</li>
 *   <li><b>SAS 표준 엔드포인트</b> ({@code /oauth2/*}, {@code /.well-known/openid-configuration}, {@code /userinfo},
 *       {@code /connect/logout}). 로그인이 안 된 브라우저는 로그인 화면 {@code /signin} 으로</li>
 *   <li><b>로그인·가입 처리</b>: 처리 {@code POST /login}·{@code POST /signup},
 *       CSRF 토큰 {@code GET /csrf}. 화면 {@code /signin}·{@code /register} 는 인증 화면 SPA({@code frontend/apps/auth}, 후속 5-4)가
 *       그리고 앞단 프록시가 그쪽으로 보낸다. SSO 로그인 세션(Spring Session Redis, 쿠키 {@code AUTH_SESSION})에 로그인 상태와
 *       CSRF 토큰을 둔다</li>
 * </ol>
 * 주소는 앱 기준 경로다. 경로 방식({@code example.com/auth/...})이면 앞단 프록시가 {@code /auth} 를 떼고
 * {@code X-Forwarded-Prefix} 를 붙이며, {@code forward-headers-strategy=framework} 가 리다이렉트·쿠키 경로에 다시 붙인다.
 */
@Configuration(proxyBeanMethods = false)
public class AuthorizationServerConfig {

    private static final String NICKNAMES = "/users/nicknames";

    @Bean
    @Order(1)
    SecurityFilterChain authorizationServerFilterChain(
            HttpSecurity http,
            JWKSource<SecurityContext> jwkSource,
            LogoutHandler ssoLogoutHandler,
            AuthorizationServerSettings settings,
            Function<OidcUserInfoAuthenticationContext, OidcUserInfo> userInfo)
            throws Exception {
        OidcLogoutAuthenticationSuccessHandler logoutSuccess = new OidcLogoutAuthenticationSuccessHandler();
        // 인가 기록을 먼저 지우고(로그인 사용자가 필요) 세션을 끝낸다
        logoutSuccess.setLogoutHandler(
                new CompositeLogoutHandler(ssoLogoutHandler, new SecurityContextLogoutHandler()));
        http.oauth2AuthorizationServer(as -> {
                    http.securityMatcher(as.getEndpointsMatcher());
                    as.oidc(oidc -> oidc.userInfoEndpoint(endpoint -> endpoint.userInfoMapper(userInfo))
                            .logoutEndpoint(logout -> logout.logoutResponseHandler(logoutSuccess)));
                })
                .authorizeHttpRequests(auth -> auth.anyRequest().authenticated())
                // 브라우저(HTML)는 로그인 화면으로. 주소는 앱 기준이라 경로 방식에서는 앞 경로가 붙는다
                .exceptionHandling(e -> e.defaultAuthenticationEntryPointFor(
                        new LoginUrlAuthenticationEntryPoint("/signin"),
                        new MediaTypeRequestMatcher(MediaType.TEXT_HTML)))
                // /userinfo 는 SAS 가 발급한 access token 으로
                .oauth2ResourceServer(rs -> rs.jwt(jwt -> jwt.decoder(accessTokenDecoder(jwkSource, settings))));
        return http.build();
    }

    /**
     * 관리자 API {@code /admin/**} (ADR 0049). 다른 서비스처럼 Gateway 가 넘긴 access token 의 ADMIN 역할만 받는다.
     * SSO 로그인 세션은 쓰지 않는다: 세션 쿠키로는 열리지 않는다.
     * 권한 주기·빼기는 SUPER_ADMIN 만(ADR 0067), 리뷰 옆에 보일 닉네임(ADR 0051)은 로그인 없이 읽는다
     */
    @Bean
    @Order(0)
    SecurityFilterChain adminApiFilterChain(
            HttpSecurity http, JWKSource<SecurityContext> jwkSource, AuthorizationServerSettings settings)
            throws Exception {
        JwtGrantedAuthoritiesConverter roles = new JwtGrantedAuthoritiesConverter();
        roles.setAuthoritiesClaimName("roles");
        roles.setAuthorityPrefix("ROLE_");
        JwtAuthenticationConverter converter = new JwtAuthenticationConverter();
        converter.setJwtGrantedAuthoritiesConverter(roles);
        return http.securityMatcher("/admin/**", NICKNAMES)
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(auth -> auth.requestMatchers(HttpMethod.GET, NICKNAMES)
                        .permitAll()
                        .requestMatchers("/admin/users/roles/**")
                        .hasRole("SUPER_ADMIN")
                        .anyRequest()
                        .hasRole("ADMIN"))
                .oauth2ResourceServer(rs -> rs.jwt(jwt ->
                        jwt.decoder(accessTokenDecoder(jwkSource, settings)).jwtAuthenticationConverter(converter)))
                .build();
    }

    /** 이 서버가 발급한 토큰의 서명·만료·발급자를 본다 */
    private static JwtDecoder accessTokenDecoder(
            JWKSource<SecurityContext> jwkSource, AuthorizationServerSettings settings) {
        NimbusJwtDecoder decoder = NimbusJwtDecoder.withJwkSource(jwkSource).build();
        decoder.setJwtValidator(JwtValidators.createDefaultWithIssuer(settings.getIssuer()));
        return decoder;
    }

    @Bean
    AuthorizationServerSettings authorizationServerSettings(@Value("${auth.issuer}") String issuer) {
        // 토큰 iss·discovery 의 기준. 끝에 / 를 붙이지 않는다(검증하는 쪽은 문자열 그대로 비교한다)
        if (issuer.endsWith("/")) {
            throw new IllegalStateException("auth.issuer(AUTH_ISSUER) 는 / 로 끝나면 안 된다: " + issuer);
        }
        return AuthorizationServerSettings.builder().issuer(issuer).build();
    }

    @Bean
    RegisteredClientRepository registeredClientRepository(JdbcTemplate jdbc) {
        return new JdbcRegisteredClientRepository(jdbc);
    }

    @Bean
    OAuth2AuthorizationService authorizationService(JdbcTemplate jdbc, RegisteredClientRepository clients) {
        return new JdbcOAuth2AuthorizationService(jdbc, clients);
    }

    @Bean
    OAuth2AuthorizationConsentService authorizationConsentService(
            JdbcTemplate jdbc, RegisteredClientRepository clients) {
        return new JdbcOAuth2AuthorizationConsentService(jdbc, clients);
    }

    /**
     * SSO 로그인 세션 쿠키. 이름을 Gateway 의 {@code GW_SESSION} 과 나눈다(로컬 개발은 포트만 다른 localhost 라 이름이 같으면
     * 서로 덮어쓴다). 경로는 요청의 context path(경로 방식이면 {@code X-Forwarded-Prefix} 의 {@code /auth})를 따른다.
     * Boot 의 {@code server.servlet.session.cookie.*} 는 내장 서버로 뜰 때만 적용되므로 코드로 둔다
     */
    @Bean
    CookieSerializer cookieSerializer(@Value("${auth.cookie.secure}") boolean secure) {
        DefaultCookieSerializer serializer = new DefaultCookieSerializer();
        serializer.setCookieName("AUTH_SESSION");
        serializer.setUseHttpOnlyCookie(true);
        serializer.setSameSite("Lax");
        serializer.setUseSecureCookie(secure);
        return serializer;
    }

    /** 클라이언트 시크릿 해시 ({@code {bcrypt}…}). 회원 비밀번호는 adapter 의 {@code PasswordHasher} 가 따로 다룬다 */
    @Bean
    PasswordEncoder passwordEncoder() {
        return PasswordEncoderFactories.createDelegatingPasswordEncoder();
    }

    /**
     * 로그인 처리 {@code POST /login}(폼, {@code _csrf}). 성공하면 저장해 둔 인가 요청으로(인가 흐름이 이어진다),
     * 없으면 역할로 고른 화면으로(ADMIN 은 관리자 화면, 그 밖은 사용자 화면, {@link RoleHome}). 브라우저가 연 {@code GET /login} 은 로그인 여부로 보낸다. 실패하면 {@code /signin?error}, 잠기면 {@code /signin?error=locked}.
     * CSRF 토큰은 세션에 두고 쿠키로 내보내지 않는다(Gateway 의 {@code XSRF-TOKEN} 쿠키와 겹치지 않게, 설계 문서 4절).
     * 로그아웃은 OIDC 로그아웃({@code /connect/logout}, 1번 체인)만 쓴다.
     * 아이디·비밀번호 확인은 {@code AuthenticationProvider} 빈(전역 AuthenticationManager)이 한다. 체인에 다시 등록하면
     * 체인 것이 실패한 뒤 전역 것이 한 번 더 확인해 실패가 두 번 세어진다
     */
    @Bean
    RoleHome roleHome(@Value("${auth.web-home}") String webHome, @Value("${auth.admin-home}") String adminHome) {
        return RoleHome.ofHomes(webHome, adminHome);
    }

    @Bean
    @Order(3)
    SecurityFilterChain loginFilterChain(
            HttpSecurity http, RoleHome roleHome, SessionAuthenticationStrategy deviceLoginRecorder) throws Exception {
        RoleHomeSuccessHandler success = new RoleHomeSuccessHandler(roleHome);
        ExceptionMappingAuthenticationFailureHandler failure = new ExceptionMappingAuthenticationFailureHandler();
        failure.setDefaultFailureUrl("/signin?error");
        failure.setExceptionMappings(Map.of(LockedException.class.getName(), "/signin?error=locked"));
        // 기기 API(/sessions, /sessions/{id})와 내 계정 API(/account/**)는 화면이 fetch 로 부른다: 로그인 화면 리다이렉트 대신 401.
        // /sessions/login·/account/login 은 브라우저가 여는 주소라 로그인 화면으로(로그인 뒤 돌아온다)
        PathPatternRequestMatcher.Builder paths = PathPatternRequestMatcher.withDefaults();
        RequestMatcher screenApi = new AndRequestMatcher(
                new OrRequestMatcher(
                        paths.matcher("/sessions"), paths.matcher("/sessions/*"), paths.matcher("/account/**")),
                new NegatedRequestMatcher(
                        new OrRequestMatcher(paths.matcher("/sessions/login"), paths.matcher("/account/login"))));
        return http.authorizeHttpRequests(auth -> auth.requestMatchers(HttpMethod.GET, "/csrf")
                        .permitAll()
                        // 인증 화면에 바로 온 브라우저: 로그인했으면 역할 화면, 아니면 로그인 화면 (SignInController)
                        .requestMatchers(HttpMethod.GET, "/login")
                        .permitAll()
                        .requestMatchers(HttpMethod.POST, "/signup")
                        .permitAll()
                        // 가입 화면의 인증 코드 메일 (ADR 0044). CSRF 토큰은 필요하다
                        .requestMatchers(HttpMethod.POST, "/account/email-codes")
                        .permitAll()
                        // 비밀번호 재설정: 로그인하지 못하는 사람이 쓴다. 확인은 메일로 받은 코드로
                        .requestMatchers(HttpMethod.POST, "/account/password-resets", "/account/password-resets/codes")
                        .permitAll()
                        // 소셜 첫 로그인의 가입 마무리: 대상은 이 세션에 둔 소셜 로그인 결과뿐이다. 끈 회사의 /social/authorization/* 은 404
                        .requestMatchers("/social/**")
                        .permitAll()
                        .requestMatchers("/actuator/health/**", "/actuator/info", "/actuator/prometheus")
                        .permitAll()
                        .requestMatchers("/error")
                        .permitAll()
                        .anyRequest()
                        .authenticated())
                .formLogin(form -> form.loginPage("/signin")
                        .loginProcessingUrl("/login")
                        .successHandler(success)
                        .failureHandler(failure)
                        .permitAll())
                .exceptionHandling(e -> e.defaultAuthenticationEntryPointFor(
                        new HttpStatusEntryPoint(HttpStatus.UNAUTHORIZED), screenApi))
                // 로그인하면 세션 id 를 바꾸고(세션 고정 방지) 그 세션을 기기로 남긴다 (후속 5-6)
                .sessionManagement(
                        session -> session.sessionAuthenticationStrategy(new CompositeSessionAuthenticationStrategy(
                                List.of(new ChangeSessionIdAuthenticationStrategy(), deviceLoginRecorder))))
                .logout(logout -> logout.disable())
                .httpBasic(basic -> basic.disable())
                .build();
    }
}
