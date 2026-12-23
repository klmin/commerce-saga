package com.klmin.commerce.authservice.auth.adapter.in.oauth;

import com.klmin.commerce.authservice.auth.domain.SocialProvider;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.Map;

/** 소셜 로그인 회사 설정. application.yml 의 {@code auth.social} (ADR 0044) */
@ConfigurationProperties("auth.social")
record SocialLoginProperties(Map<SocialProvider, Client> providers) {

    SocialLoginProperties {
        providers = providers == null ? Map.of() : Map.copyOf(providers);
    }

    /** @param issuer ID token 의 {@code iss} 로 확인할 값 */
    record Client(String clientId, String clientSecret, String issuer, String authorizationUri, String tokenUri,
                  String jwkSetUri) {

        boolean configured() {
            return clientId != null && !clientId.isBlank();
        }

        @Override
        public String toString() {
            return "Client[clientId=" + clientId + ", clientSecret=***]";
        }
    }
}
