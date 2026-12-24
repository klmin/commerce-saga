package com.klmin.commerce.gateway;

import java.time.Duration;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.client.OAuth2AuthorizeRequest;
import org.springframework.security.oauth2.client.ReactiveOAuth2AuthorizedClientManager;
import org.springframework.security.oauth2.client.authentication.OAuth2AuthenticationToken;
import org.springframework.security.oauth2.core.OAuth2AuthorizationException;
import org.springframework.security.oauth2.core.oidc.StandardClaimNames;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

/**
 * 회원의 지금 닉네임 (ADR 0044). 세션의 ID 토큰은 만들 때의 값이라 내 계정에서 바꿔도 다음 갱신까지 옛 이름이다.
 * 그래서 화면을 열 때마다 SAS 의 표준 {@code /userinfo} 에 묻는다.
 * 이름은 화면에만 쓰므로 SAS 가 늦거나 답하지 못하면 비우고, 부르는 쪽이 ID 토큰의 이름을 쓴다
 */
@Component
class CurrentNickname {

    private static final Logger log = LoggerFactory.getLogger(CurrentNickname.class);
    /**
     * 토큰 갱신까지 합친 시간. 잠금을 잡은 갱신은 여기서 끊어도 따로 끝까지 가서 새 토큰을 저장한다(ADR 0031).
     * 잠금을 기다리다 직접 갱신하는 경로에 닿지 않게 {@code gateway.bff.refresh.wait-timeout}(10초)보다 짧게 둔다
     */
    private static final Duration TIMEOUT = Duration.ofSeconds(2);

    private static final ParameterizedTypeReference<Map<String, Object>> CLAIMS = new ParameterizedTypeReference<>() {};

    private final ReactiveOAuth2AuthorizedClientManager clients;
    private final WebClient sas;

    CurrentNickname(ReactiveOAuth2AuthorizedClientManager clients, BffProperties properties) {
        this.clients = clients;
        this.sas = WebClient.create(properties.internalUrl());
    }

    /** BFF 세션의 회원만. 토큰을 갱신하다 로그인이 끝난 것을 알게 되면 다른 API 처럼 오류로 끝난다({@link RefreshFailureFilter} → 401) */
    Mono<String> of(Authentication authentication, ServerWebExchange exchange) {
        if (!(authentication instanceof OAuth2AuthenticationToken login)) {
            return Mono.empty();
        }
        OAuth2AuthorizeRequest request = OAuth2AuthorizeRequest.withClientRegistrationId(
                        login.getAuthorizedClientRegistrationId())
                .principal(login)
                .attribute(ServerWebExchange.class.getName(), exchange)
                .build();
        return clients.authorize(request)
                .flatMap(client -> nickname(client.getAccessToken().getTokenValue()))
                .timeout(TIMEOUT)
                .onErrorResume(e -> !signedOut(e), e -> {
                    log.warn("지금 닉네임을 읽지 못해 로그인 때의 이름을 쓴다: {}", e.toString());
                    return Mono.empty();
                });
    }

    private Mono<String> nickname(String accessToken) {
        return sas.get()
                .uri("/userinfo")
                .headers(headers -> headers.setBearerAuth(accessToken))
                .retrieve()
                .bodyToMono(CLAIMS)
                .flatMap(claims -> Mono.justOrEmpty(claims.get(StandardClaimNames.NICKNAME)))
                .cast(String.class);
    }

    private static boolean signedOut(Throwable e) {
        return e instanceof OAuth2AuthorizationException refused
                && RefreshFailureFilter.SIGNED_OUT.contains(refused.getError().getErrorCode());
    }
}
