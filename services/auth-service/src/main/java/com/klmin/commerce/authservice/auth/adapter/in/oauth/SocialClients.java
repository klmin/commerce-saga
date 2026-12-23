package com.klmin.commerce.authservice.auth.adapter.in.oauth;

import com.klmin.commerce.authservice.auth.application.port.in.SendEmailCodeUseCase;
import com.klmin.commerce.authservice.auth.domain.SocialProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.security.oauth2.core.ClientAuthenticationMethod;
import org.springframework.security.oauth2.core.oidc.IdTokenClaimNames;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 켜진 소셜 로그인 회사. 이메일 인증을 끈 환경이면 가입을 마칠 수 없으므로 없다 */
@Component
public class SocialClients {

    private final Map<String, ClientRegistration> registrations = new LinkedHashMap<>();

    SocialClients(SocialLoginProperties properties, SendEmailCodeUseCase emailCodes, @Value("${auth.issuer}") String issuer) {
        if (!emailCodes.enabled()) {
            return;
        }
        for (SocialProvider provider : SocialProvider.values()) {
            SocialLoginProperties.Client client = properties.providers().get(provider);
            if (client != null && client.configured()) {
                registrations.put(provider.id(), registration(provider, client, issuer));
            }
        }
    }

    /** 화면이 버튼을 보일 회사 (예: {@code google}) */
    public List<String> ids() {
        return new ArrayList<>(registrations.keySet());
    }

    /** 없으면 null ({@code ClientRegistrationRepository} 의 약속) */
    ClientRegistration find(String id) {
        return registrations.get(id);
    }

    private static ClientRegistration registration(SocialProvider provider, SocialLoginProperties.Client client, String issuer) {
        if (client.clientSecret() == null || client.clientSecret().isBlank()) {
            throw new IllegalStateException("auth.social.providers." + provider.id() + ".client-secret 이 비어 있다");
        }
        // 돌아올 주소는 요청의 Host 가 아니라 우리 공개 주소로 만든다. PKCE 는 기본으로 켜져 있다
        return ClientRegistration.withRegistrationId(provider.id())
                .clientId(client.clientId())
                .clientSecret(client.clientSecret())
                .clientAuthenticationMethod(ClientAuthenticationMethod.CLIENT_SECRET_POST) // Kakao 는 본문으로만 받는다
                .authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE)
                .redirectUri(issuer + "/social/callback/" + provider.id())
                .scope(client.scopes())
                .authorizationUri(client.authorizationUri())
                .tokenUri(client.tokenUri())
                .jwkSetUri(client.jwkSetUri())
                .issuerUri(client.issuer())
                .userInfoUri(client.userInfoUri())
                .userNameAttributeName(client.oidc() ? IdTokenClaimNames.SUB : NaverUserService.ID)
                .build();
    }
}
