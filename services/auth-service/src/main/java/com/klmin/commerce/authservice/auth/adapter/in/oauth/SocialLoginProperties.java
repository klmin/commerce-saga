package com.klmin.commerce.authservice.auth.adapter.in.oauth;

import com.klmin.commerce.authservice.auth.domain.SocialProvider;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.List;
import java.util.Map;

/** 소셜 로그인 회사 설정. application.yml 의 {@code auth.social} (ADR 0044) */
@ConfigurationProperties("auth.social")
record SocialLoginProperties(Map<SocialProvider, Client> providers) {

    SocialLoginProperties {
        providers = providers == null ? Map.of() : Map.copyOf(providers);
    }

    /**
     * OIDC 회사는 ID token 으로({@code issuer}·{@code jwkSetUri}), OAuth2 만 되는 회사는 사용자 정보 API 로({@code userInfoUri}) 사용자를 확인한다
     *
     * @param issuer ID token 의 {@code iss} 로 확인할 값
     * @param scopes 이메일까지만 달라고 한다. 비면 회사 콘솔에서 정한 항목을 받는다
     */
    record Client(String clientId, String clientSecret, String issuer, String authorizationUri, String tokenUri,
                  String jwkSetUri, String userInfoUri, List<String> scopes) {

        Client {
            scopes = scopes == null ? List.of() : List.copyOf(scopes);
        }

        boolean oidc() {
            return userInfoUri == null || userInfoUri.isBlank();
        }

        boolean configured() {
            return clientId != null && !clientId.isBlank();
        }

        @Override
        public String toString() {
            return "Client[clientId=" + clientId + ", clientSecret=***]";
        }
    }
}
