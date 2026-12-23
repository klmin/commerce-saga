package com.klmin.commerce.authservice.auth.adapter.in.oauth;

import com.klmin.commerce.authservice.auth.domain.SocialProvider;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.client.ClientHttpRequestFactory;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.http.converter.FormHttpMessageConverter;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClient;
import org.springframework.security.oauth2.client.endpoint.OAuth2AccessTokenResponseClient;
import org.springframework.security.oauth2.client.endpoint.OAuth2AuthorizationCodeGrantRequest;
import org.springframework.security.oauth2.client.endpoint.RestClientAuthorizationCodeTokenResponseClient;
import org.springframework.security.oauth2.client.http.OAuth2ErrorResponseErrorHandler;
import org.springframework.security.oauth2.client.web.DefaultOAuth2AuthorizationRequestResolver;
import org.springframework.security.oauth2.client.web.OAuth2AuthorizationRequestResolver;
import org.springframework.security.oauth2.client.web.OAuth2AuthorizedClientRepository;
import org.springframework.security.oauth2.core.endpoint.OAuth2ParameterNames;
import org.springframework.security.oauth2.core.http.converter.OAuth2AccessTokenResponseHttpMessageConverter;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.session.NullAuthenticatedSessionStrategy;
import org.springframework.security.web.context.RequestAttributeSecurityContextRepository;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.security.web.util.matcher.RequestMatcher;
import org.springframework.security.web.util.matcher.RequestMatchers;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestClient;

import java.net.http.HttpClient;
import java.time.Duration;
import java.util.stream.Stream;

/**
 * 소셜 회사로 보내고({@code GET /social/authorization/{회사}}) 돌아온 코드를 확인하는({@code /social/callback/{회사}}) 필터 체인 (ADR 0044 1절).
 * <p>
 * 여기서 확인된 사용자는 <b>회사의 사용자</b>이지 우리 회원이 아니다. 그대로 세션에 두면 SAS 가 로그인한 회원으로 볼 수 있으므로
 * 세션에 저장하지 않고(요청 안에서만), {@link SocialLoginSuccessHandler} 가 우리 회원을 찾은 뒤에만 로그인시킨다
 */
@Configuration(proxyBeanMethods = false)
class SocialLoginConfig {

    @Bean
    @Order(2)
    SecurityFilterChain socialLoginFilterChain(HttpSecurity http, SocialClients clients,
                                               SocialLoginSuccessHandler success) throws Exception {
        PathPatternRequestMatcher.Builder paths = PathPatternRequestMatcher.withDefaults();
        RequestMatcher[] enabled = clients.ids().stream()
                .flatMap(id -> Stream.of("/social/authorization/" + id, "/social/callback/" + id))
                .map(paths::matcher).toArray(RequestMatcher[]::new);
        return http
                // 켜진 회사의 주소만 받는다. 나머지는 로그인 체인에서 404
                .securityMatcher(RequestMatchers.anyOf(enabled))
                .oauth2Login(login -> login
                        .clientRegistrationRepository(clients::find)
                        .authorizedClientRepository(new DiscardTokens())
                        .loginPage("/signin")
                        .authorizationEndpoint(endpoint -> endpoint.authorizationRequestResolver(authorizationRequests(clients)))
                        .redirectionEndpoint(endpoint -> endpoint.baseUri("/social/callback/*"))
                        .tokenEndpoint(endpoint -> endpoint.accessTokenResponseClient(tokenClient(requestFactory())))
                        .userInfoEndpoint(endpoint -> endpoint.userService(new NaverUserService(requestFactory())))
                        .successHandler(success)
                        .failureHandler(success::onFailure))
                .securityContext(context -> context.securityContextRepository(new RequestAttributeSecurityContextRepository()))
                .sessionManagement(session -> session.sessionAuthenticationStrategy(new NullAuthenticatedSessionStrategy()))
                .authorizeHttpRequests(auth -> auth.anyRequest().permitAll())
                .logout(logout -> logout.disable())
                .build();
    }

    /** 기본 클라이언트에는 시간 제한이 없다. 회사가 답하지 않을 때 요청 스레드가 묶이지 않게 한다 */
    private static ClientHttpRequestFactory requestFactory() {
        JdkClientHttpRequestFactory requests = new JdkClientHttpRequestFactory(
                HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build());
        requests.setReadTimeout(Duration.ofSeconds(5));
        return requests;
    }

    /** 회사 로그인 화면으로 보내는 요청. Kakao 는 scope 를 공백이 아니라 쉼표로 나눈다 */
    private static OAuth2AuthorizationRequestResolver authorizationRequests(SocialClients clients) {
        DefaultOAuth2AuthorizationRequestResolver resolver =
                new DefaultOAuth2AuthorizationRequestResolver(clients::find, "/social/authorization");
        resolver.setAuthorizationRequestCustomizer(request -> request.attributes(attributes -> {
            if (SocialProvider.KAKAO.id().equals(attributes.get(OAuth2ParameterNames.REGISTRATION_ID))) {
                request.parameters(query -> query.computeIfPresent(OAuth2ParameterNames.SCOPE,
                        (name, scope) -> scope.toString().replace(' ', ',')));
            }
        }));
        return resolver;
    }

    /** Naver 는 토큰 요청에도 인가 때의 state 를 받는다 */
    private static MultiValueMap<String, String> naverState(OAuth2AuthorizationCodeGrantRequest grant) {
        MultiValueMap<String, String> parameters = new LinkedMultiValueMap<>();
        if (SocialProvider.NAVER.id().equals(grant.getClientRegistration().getRegistrationId())) {
            parameters.add(OAuth2ParameterNames.STATE, grant.getAuthorizationExchange().getAuthorizationRequest().getState());
        }
        return parameters;
    }

    static OAuth2AccessTokenResponseClient<OAuth2AuthorizationCodeGrantRequest> tokenClient(ClientHttpRequestFactory requests) {
        OAuth2ErrorResponseErrorHandler errors = new OAuth2ErrorResponseErrorHandler();
        RestClientAuthorizationCodeTokenResponseClient client = new RestClientAuthorizationCodeTokenResponseClient();
        client.addParametersConverter(SocialLoginConfig::naverState);
        client.setRestClient(RestClient.builder()
                .requestFactory(requests)
                .configureMessageConverters(converters -> converters
                        .addCustomConverter(new FormHttpMessageConverter())
                        .addCustomConverter(new OAuth2AccessTokenResponseHttpMessageConverter()))
                .defaultStatusHandler(HttpStatusCode::isError,
                        (request, response) -> errors.handleError(request.getURI(), request.getMethod(), response))
                .build());
        return client;
    }

    /** 회사의 토큰은 사용자를 확인하는 데만 쓰고 남기지 않는다 */
    private static final class DiscardTokens implements OAuth2AuthorizedClientRepository {

        @Override
        public <T extends OAuth2AuthorizedClient> T loadAuthorizedClient(String id, Authentication principal,
                                                                         HttpServletRequest request) {
            return null;
        }

        @Override
        public void saveAuthorizedClient(OAuth2AuthorizedClient client, Authentication principal,
                                         HttpServletRequest request, HttpServletResponse response) {
        }

        @Override
        public void removeAuthorizedClient(String id, Authentication principal, HttpServletRequest request,
                                           HttpServletResponse response) {
        }
    }
}
