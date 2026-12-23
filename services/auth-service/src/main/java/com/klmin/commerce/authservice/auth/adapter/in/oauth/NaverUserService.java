package com.klmin.commerce.authservice.auth.adapter.in.oauth;

import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.client.ClientHttpRequestFactory;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.oauth2.client.userinfo.OAuth2UserRequest;
import org.springframework.security.oauth2.client.userinfo.OAuth2UserService;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.oidc.StandardClaimNames;
import org.springframework.security.oauth2.core.user.DefaultOAuth2User;
import org.springframework.security.oauth2.core.user.OAuth2User;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.util.HashMap;
import java.util.Map;

/**
 * Naver 는 ID token 을 쓰지 않으므로 사용자 정보 API 로 확인한다. 답의 {@code response} 안에서 사용자 id 와 이메일만 꺼내
 * 뒤(성공 처리)에서는 OIDC 회사와 똑같이 다룬다 (ADR 0044 1절)
 */
class NaverUserService implements OAuth2UserService<OAuth2UserRequest, OAuth2User> {

    static final String ID = "id";

    private final RestClient rest;

    NaverUserService(ClientHttpRequestFactory requests) {
        this.rest = RestClient.builder().requestFactory(requests).build();
    }

    @Override
    public OAuth2User loadUser(OAuth2UserRequest request) {
        return new DefaultOAuth2User(AuthorityUtils.NO_AUTHORITIES, profile(fetch(request)), ID);
    }

    private Map<String, Object> fetch(OAuth2UserRequest request) {
        try {
            return rest.get().uri(request.getClientRegistration().getProviderDetails().getUserInfoEndpoint().getUri())
                    .headers(headers -> headers.setBearerAuth(request.getAccessToken().getTokenValue()))
                    .retrieve().body(new ParameterizedTypeReference<>() {
                    });
        } catch (RestClientException e) {
            throw new OAuth2AuthenticationException(new OAuth2Error("user_info_request_failed"), e);
        }
    }

    /** {@code {"resultcode":"00","message":"success","response":{"id":"…","email":"…"}}} */
    private static Map<String, Object> profile(Map<String, Object> body) {
        if (body == null || !(body.get("response") instanceof Map<?, ?> response)
                || !(response.get(ID) instanceof String id) || id.isBlank()) {
            throw new OAuth2AuthenticationException(new OAuth2Error("invalid_user_info_response"));
        }
        Map<String, Object> profile = new HashMap<>(Map.of(ID, id));
        if (response.get(StandardClaimNames.EMAIL) instanceof String email) { // 동의하지 않으면 없다
            profile.put(StandardClaimNames.EMAIL, email);
        }
        return profile;
    }
}
