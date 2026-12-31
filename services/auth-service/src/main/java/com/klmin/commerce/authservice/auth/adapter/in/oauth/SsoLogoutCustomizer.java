package com.klmin.commerce.authservice.auth.adapter.in.oauth;

import com.nimbusds.jose.jwk.source.JWKSource;
import com.nimbusds.jose.proc.SecurityContext;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.configurers.oauth2.server.authorization.OidcLogoutEndpointConfigurer;
import org.springframework.security.oauth2.server.authorization.client.RegisteredClientRepository;
import org.springframework.security.oauth2.server.authorization.oidc.web.authentication.OidcLogoutAuthenticationSuccessHandler;
import org.springframework.security.oauth2.server.authorization.settings.AuthorizationServerSettings;
import org.springframework.stereotype.Component;

/**
 * SAS 의 OIDC 로그아웃을 우리 것으로 바꾼다 (ADR 0071). {@link IdTokenHintLogoutProvider} 는 빈으로 두지 않는다:
 * AuthenticationProvider 빈이 둘이면 폼 로그인의 {@link PasswordAuthenticationProvider} 가 자동으로 등록되지 않는다
 */
@Component
class SsoLogoutCustomizer implements Customizer<OidcLogoutEndpointConfigurer> {

    private final IdTokenHintLogoutProvider provider;
    private final OidcLogoutAuthenticationSuccessHandler success = new OidcLogoutAuthenticationSuccessHandler();

    SsoLogoutCustomizer(
            SsoLogoutHandler handler,
            RegisteredClientRepository clients,
            JWKSource<SecurityContext> jwkSource,
            AuthorizationServerSettings settings) {
        this.provider = new IdTokenHintLogoutProvider(clients, jwkSource, settings.getIssuer());
        this.success.setLogoutHandler(handler);
    }

    @Override
    public void customize(OidcLogoutEndpointConfigurer logout) {
        // 기본 provider 를 남기면 우리가 거절한 요청을 다시 판단하므로 바꿔 끼운다
        logout.logoutResponseHandler(success).authenticationProviders(providers -> {
            providers.clear();
            providers.add(provider);
        });
    }
}
