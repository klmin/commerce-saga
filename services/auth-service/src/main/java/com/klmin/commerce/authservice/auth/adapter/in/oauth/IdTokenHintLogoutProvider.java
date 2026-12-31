package com.klmin.commerce.authservice.auth.adapter.in.oauth;

import com.nimbusds.jose.jwk.source.JWKSource;
import com.nimbusds.jose.proc.SecurityContext;
import java.util.function.Consumer;
import org.springframework.security.authentication.AuthenticationProvider;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2ErrorCodes;
import org.springframework.security.oauth2.core.oidc.IdTokenClaimNames;
import org.springframework.security.oauth2.core.oidc.OidcIdToken;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.security.oauth2.jwt.JwtIssuerValidator;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.server.authorization.client.RegisteredClient;
import org.springframework.security.oauth2.server.authorization.client.RegisteredClientRepository;
import org.springframework.security.oauth2.server.authorization.oidc.authentication.OidcLogoutAuthenticationContext;
import org.springframework.security.oauth2.server.authorization.oidc.authentication.OidcLogoutAuthenticationToken;
import org.springframework.security.oauth2.server.authorization.oidc.authentication.OidcLogoutAuthenticationValidator;

/**
 * OIDC 로그아웃 요청의 {@code id_token_hint} 를 서명으로 확인한다 (ADR 0071). SAS 의 기본 provider 를 대신한다: 기본은 인가 기록에서
 * ID token 을 찾고 지금 SSO 세션의 것인지까지 봐서, 다른 서비스가 자기 세션에 오래 들고 있던 ID token 이면 400 에서 멈춘다.
 * 만료는 보지 않는다(명세가 받으라고 한다). 무엇을 끝낼지는 {@link SsoLogoutHandler} 가 정한다
 */
class IdTokenHintLogoutProvider implements AuthenticationProvider {

    private static final String SPEC =
            "https://openid.net/specs/openid-connect-rpinitiated-1_0.html#ValidationAndErrorHandling";

    private final RegisteredClientRepository clients;
    private final JwtDecoder decoder;
    /** 돌아갈 주소가 그 클라이언트에 등록된 것인지 */
    private final Consumer<OidcLogoutAuthenticationContext> redirectValidator = new OidcLogoutAuthenticationValidator();

    IdTokenHintLogoutProvider(RegisteredClientRepository clients, JWKSource<SecurityContext> jwkSource, String issuer) {
        this.clients = clients;
        NimbusJwtDecoder signatureAndIssuer =
                NimbusJwtDecoder.withJwkSource(jwkSource).build();
        signatureAndIssuer.setJwtValidator(new JwtIssuerValidator(issuer));
        this.decoder = signatureAndIssuer;
    }

    @Override
    public Authentication authenticate(Authentication authentication) {
        OidcLogoutAuthenticationToken request = (OidcLogoutAuthenticationToken) authentication;
        Jwt jwt = decode(request.getIdTokenHint());
        // azp 는 ID token 에만 있다: 같은 키로 서명한 access token 은 받지 않는다
        String clientId = jwt.getClaimAsString(IdTokenClaimNames.AZP);
        RegisteredClient client = clientId == null ? null : clients.findByClientId(clientId);
        if (client == null || jwt.getAudience() == null || !jwt.getAudience().contains(clientId)) {
            throw invalid(OAuth2ErrorCodes.INVALID_TOKEN, "id_token_hint");
        }
        if (request.getClientId() != null && !request.getClientId().equals(clientId)) {
            throw invalid(OAuth2ErrorCodes.INVALID_REQUEST, "client_id");
        }
        redirectValidator.accept(OidcLogoutAuthenticationContext.with(request)
                .registeredClient(client)
                .build());
        OidcIdToken idToken =
                new OidcIdToken(jwt.getTokenValue(), jwt.getIssuedAt(), jwt.getExpiresAt(), jwt.getClaims());
        return new OidcLogoutAuthenticationToken(
                idToken,
                (Authentication) request.getPrincipal(),
                request.getSessionId(),
                request.getClientId(),
                request.getPostLogoutRedirectUri(),
                request.getState());
    }

    @Override
    public boolean supports(Class<?> authentication) {
        return OidcLogoutAuthenticationToken.class.isAssignableFrom(authentication);
    }

    private Jwt decode(String idToken) {
        try {
            return decoder.decode(idToken);
        } catch (JwtException e) {
            throw invalid(OAuth2ErrorCodes.INVALID_TOKEN, "id_token_hint");
        }
    }

    private static OAuth2AuthenticationException invalid(String code, String parameter) {
        return new OAuth2AuthenticationException(
                new OAuth2Error(code, "OpenID Connect 1.0 Logout Request Parameter: " + parameter, SPEC));
    }
}
