package com.klmin.commerce.authservice.auth.adapter.in.oauth;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.client.ClientHttpRequestFactory;
import org.springframework.mock.http.client.MockClientHttpRequest;
import org.springframework.mock.http.client.MockClientHttpResponse;
import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.client.userinfo.OAuth2UserRequest;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.security.oauth2.core.OAuth2AccessToken;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.core.user.OAuth2User;

import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class NaverUserServiceTest {

    @Test
    void 토큰으로_조회한_답에서_사용자_id_와_이메일만_꺼낸다() {
        MockClientHttpRequest sent = new MockClientHttpRequest();
        sent.setResponse(json(200, """
                {"resultcode":"00","message":"success","response":{"id":"n-1","email":"a@example.com","name":"홍길동"}}"""));

        OAuth2User user = new NaverUserService((uri, method) -> sent).loadUser(request());

        assertThat(user.getName()).isEqualTo("n-1");
        assertThat(user.getAttributes()).containsOnlyKeys("id", "email");
        assertThat(sent.getHeaders().getFirst(HttpHeaders.AUTHORIZATION)).isEqualTo("Bearer token");
    }

    /** 다른 예외로 새면 로그인 화면으로 돌아가지 못하고 500 이 된다 */
    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "401 | {\"resultcode\":\"024\"}", "500 | {}", "200 | not-json", "200 | {\"resultcode\":\"00\"}"})
    void 조회에_실패하면_로그인_실패다(int status, String body) {
        assertFails((uri, method) -> {
            MockClientHttpRequest request = new MockClientHttpRequest();
            request.setResponse(json(status, body));
            return request;
        });
    }

    @Test
    void 답이_없어도_로그인_실패다() {
        assertFails((uri, method) -> {
            throw new SocketTimeoutException("read timed out");
        });
    }

    private static void assertFails(ClientHttpRequestFactory requests) {
        assertThatThrownBy(() -> new NaverUserService(requests).loadUser(request()))
                .isInstanceOf(OAuth2AuthenticationException.class);
    }

    private static MockClientHttpResponse json(int status, String body) {
        MockClientHttpResponse response = new MockClientHttpResponse(body.getBytes(StandardCharsets.UTF_8), HttpStatus.valueOf(status));
        response.getHeaders().setContentType(MediaType.APPLICATION_JSON);
        return response;
    }

    private static OAuth2UserRequest request() {
        ClientRegistration naver = ClientRegistration.withRegistrationId("naver").clientId("test-client")
                .authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE).redirectUri("http://localhost/callback")
                .authorizationUri("http://naver.test/authorize").tokenUri("http://naver.test/token")
                .userInfoUri("http://naver.test/me").userNameAttributeName(NaverUserService.ID).build();
        Instant now = Instant.parse("2026-12-23T00:00:00Z");
        return new OAuth2UserRequest(naver, new OAuth2AccessToken(OAuth2AccessToken.TokenType.BEARER, "token", now, now.plusSeconds(60)));
    }
}
