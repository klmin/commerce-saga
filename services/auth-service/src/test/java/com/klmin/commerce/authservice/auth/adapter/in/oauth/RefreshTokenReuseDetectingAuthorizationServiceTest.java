package com.klmin.commerce.authservice.auth.adapter.in.oauth;

import com.klmin.commerce.authservice.auth.application.port.in.RefreshTokenReuseUseCase;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.security.oauth2.core.OAuth2AccessToken;
import org.springframework.security.oauth2.core.OAuth2RefreshToken;
import org.springframework.security.oauth2.server.authorization.InMemoryOAuth2AuthorizationService;
import org.springframework.security.oauth2.server.authorization.OAuth2Authorization;
import org.springframework.security.oauth2.server.authorization.OAuth2TokenType;
import org.springframework.security.oauth2.server.authorization.client.RegisteredClient;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

class RefreshTokenReuseDetectingAuthorizationServiceTest {

    static final Instant LOGIN = Instant.parse("2026-12-08T00:00:00Z");
    static final Instant LOGIN_EXPIRY = LOGIN.plusSeconds(14 * 24 * 3600);
    static final RegisteredClient CLIENT = RegisteredClient.withId("gateway-web").clientId("gateway-web")
            .authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE)
            .authorizationGrantType(AuthorizationGrantType.REFRESH_TOKEN)
            .redirectUri("http://localhost/login/oauth2/code/gateway-web").scope("openid").build();

    final InMemoryOAuth2AuthorizationService store = new InMemoryOAuth2AuthorizationService();
    /** 옛 토큰 원문 → 인가 기록 id (실제는 해시) */
    final Map<String, String> rotated = new HashMap<>();
    final List<Instant> rememberedUntil = new ArrayList<>();
    boolean rememberFails;
    RefreshTokenReuseDetectingAuthorizationService service;

    @BeforeEach
    void setUp() {
        StaticListableBeanFactory beans = new StaticListableBeanFactory();
        beans.addBean("reuse", new RefreshTokenReuseUseCase() {
            @Override
            public void rotated(String authorizationId, String previousToken, Instant previousExpiresAt) {
                if (rememberFails) {
                    throw new IllegalStateException("redis down");
                }
                rotated.put(previousToken, authorizationId);
                rememberedUntil.add(previousExpiresAt);
            }

            @Override
            public Optional<String> detectReuse(String token) {
                return Optional.ofNullable(rotated.get(token));
            }
        });
        service = new RefreshTokenReuseDetectingAuthorizationService(store,
                beans.getBeanProvider(RefreshTokenReuseUseCase.class));
    }

    @Test
    void 처음_저장과_같은_토큰의_재저장은_기억하지_않는다() {
        OAuth2Authorization first = authorization("a-1", "rt-1", LOGIN, LOGIN_EXPIRY);
        service.save(first);
        service.save(first);

        assertThat(rotated).isEmpty();
        assertThat(service.findByToken("rt-1", OAuth2TokenType.REFRESH_TOKEN)).isNotNull();
    }

    @Test
    void 회전하면_옛_토큰을_그_만료까지_기억하고_새_토큰의_만료는_처음_만료를_넘지_않는다() {
        service.save(authorization("a-1", "rt-1", LOGIN, LOGIN_EXPIRY));
        Instant later = LOGIN.plusSeconds(3600);
        service.save(authorization("a-1", "rt-2", later, later.plusSeconds(14 * 24 * 3600)));

        assertThat(rotated).containsExactly(Map.entry("rt-1", "a-1"));
        assertThat(rememberedUntil).containsExactly(LOGIN_EXPIRY);
        OAuth2Authorization saved = store.findById("a-1");
        assertThat(saved.getRefreshToken().getToken().getTokenValue()).isEqualTo("rt-2");
        assertThat(saved.getRefreshToken().getToken().getExpiresAt()).isEqualTo(LOGIN_EXPIRY);
        assertThat(saved.getRefreshToken().getToken().getIssuedAt()).isEqualTo(later);
    }

    @Test
    void 옛_토큰_기억이_실패하면_인가_기록을_바꾸지_않아_옛_토큰으로_다시_갱신할_수_있다() {
        service.save(authorization("a-1", "rt-1", LOGIN, LOGIN_EXPIRY));
        rememberFails = true;

        org.assertj.core.api.Assertions.assertThatThrownBy(
                () -> service.save(authorization("a-1", "rt-2", LOGIN.plusSeconds(60), LOGIN_EXPIRY)))
                .isInstanceOf(IllegalStateException.class);

        assertThat(store.findById("a-1").getRefreshToken().getToken().getTokenValue()).isEqualTo("rt-1");
        assertThat(service.findByToken("rt-1", OAuth2TokenType.REFRESH_TOKEN)).isNotNull();
    }

    @Test
    void 이미_바뀐_옛_토큰이_오면_그_인가_기록을_지우고_찾지_못한_것으로() {
        service.save(authorization("a-1", "rt-1", LOGIN, LOGIN_EXPIRY));
        service.save(authorization("a-1", "rt-2", LOGIN.plusSeconds(60), LOGIN_EXPIRY));
        service.save(authorization("a-2", "other", LOGIN, LOGIN_EXPIRY));

        assertThat(service.findByToken("rt-1", OAuth2TokenType.REFRESH_TOKEN)).isNull();

        assertThat(store.findById("a-1")).isNull();
        assertThat(service.findByToken("rt-2", OAuth2TokenType.REFRESH_TOKEN)).isNull();
        assertThat(store.findById("a-2")).isNotNull();
    }

    @Test
    void 종류를_모를_때도_옛_refresh_token_이면_끊는다() {
        service.save(authorization("a-1", "rt-1", LOGIN, LOGIN_EXPIRY));
        service.save(authorization("a-1", "rt-2", LOGIN.plusSeconds(60), LOGIN_EXPIRY));

        assertThat(service.findByToken("rt-1", null)).isNull();
        assertThat(store.findById("a-1")).isNull();
    }

    @Test
    void 다른_종류의_토큰이나_모르는_토큰은_아무것도_지우지_않는다() {
        service.save(authorization("a-1", "rt-1", LOGIN, LOGIN_EXPIRY));
        service.save(authorization("a-1", "rt-2", LOGIN.plusSeconds(60), LOGIN_EXPIRY));

        assertThat(service.findByToken("rt-1", OAuth2TokenType.ACCESS_TOKEN)).isNull();
        assertThat(service.findByToken("unknown", OAuth2TokenType.REFRESH_TOKEN)).isNull();
        assertThat(store.findById("a-1")).isNotNull();
    }

    static OAuth2Authorization authorization(String id, String refreshToken, Instant issuedAt, Instant expiresAt) {
        return OAuth2Authorization.withRegisteredClient(CLIENT)
                .id(id)
                .principalName("01900000-0000-7000-8001-000000000001")
                .authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE)
                .accessToken(new OAuth2AccessToken(OAuth2AccessToken.TokenType.BEARER, "at-" + refreshToken,
                        issuedAt, issuedAt.plusSeconds(900)))
                .refreshToken(new OAuth2RefreshToken(refreshToken, issuedAt, expiresAt))
                .build();
    }
}
