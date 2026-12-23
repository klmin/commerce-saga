package com.klmin.commerce.authservice.auth.adapter.in.oauth;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.mock.http.client.MockClientHttpRequest;
import org.springframework.mock.http.client.MockClientHttpResponse;
import org.springframework.security.oauth2.client.endpoint.OAuth2AuthorizationCodeGrantRequest;
import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.security.oauth2.core.ClientAuthenticationMethod;
import org.springframework.security.oauth2.core.endpoint.OAuth2AuthorizationExchange;
import org.springframework.security.oauth2.core.endpoint.OAuth2AuthorizationRequest;
import org.springframework.security.oauth2.core.endpoint.OAuth2AuthorizationResponse;

import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;

/** 가짜 OIDC 서버는 토큰 요청의 내용을 따지지 않으므로 보내는 본문을 직접 본다 */
class SocialTokenRequestTest {

    @ParameterizedTest
    @CsvSource({"google, false", "kakao, false", "naver, true"})
    void 시크릿은_본문으로_보내고_네이버에만_인가_때의_state_를_더한다(String provider, boolean state) {
        MockClientHttpRequest sent = new MockClientHttpRequest();
        MockClientHttpResponse token = new MockClientHttpResponse(
                "{\"access_token\":\"t\",\"token_type\":\"bearer\",\"expires_in\":\"3600\"}".getBytes(StandardCharsets.UTF_8), HttpStatus.OK);
        token.getHeaders().setContentType(MediaType.APPLICATION_JSON);
        sent.setResponse(token);

        assertThat(SocialLoginConfig.tokenClient((uri, method) -> sent).getTokenResponse(grant(provider)).getAccessToken()
                .getTokenValue()).isEqualTo("t");

        assertThat(sent.getBodyAsString().split("&")).contains("client_id=test-client", "client_secret=test-secret", "code=c-1");
        assertThat(sent.getBodyAsString().contains("state=s-1")).isEqualTo(state);
    }

    private static OAuth2AuthorizationCodeGrantRequest grant(String provider) {
        String callback = "http://localhost/social/callback/" + provider;
        ClientRegistration client = ClientRegistration.withRegistrationId(provider)
                .clientId("test-client").clientSecret("test-secret")
                .clientAuthenticationMethod(ClientAuthenticationMethod.CLIENT_SECRET_POST)
                .authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE).redirectUri(callback)
                .authorizationUri("http://social.test/authorize").tokenUri("http://social.test/token").build();
        return new OAuth2AuthorizationCodeGrantRequest(client, new OAuth2AuthorizationExchange(
                OAuth2AuthorizationRequest.authorizationCode().clientId("test-client").redirectUri(callback)
                        .authorizationUri("http://social.test/authorize").state("s-1").build(),
                OAuth2AuthorizationResponse.success("c-1").redirectUri(callback).state("s-1").build()));
    }
}
