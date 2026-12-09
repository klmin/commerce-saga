package com.klmin.commerce.gateway;

import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.AuthenticationServiceException;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebFilter;
import org.springframework.web.server.WebFilterChain;
import reactor.core.publisher.Mono;

import java.nio.charset.StandardCharsets;

/**
 * Back-Channel Logout 주소에 온 토큰이 모양부터 틀렸으면 400 (ADR 0034, OIDC Back-Channel Logout 2.8).
 * Spring Security 7.2 의 logout token 검증기는 {@code events} 클레임이 없으면 검증 오류가 아니라 {@code IllegalArgumentException}
 * 을 던져 500 이 된다. 토큰은 어차피 받지 않고 세션도 남지만, 보낸 쪽에 "토큰이 틀렸다"를 알리고 서버 오류 로그를 남기지 않는다.
 * 그 밖의 인증 서비스 오류(JWKS 를 못 읽음 등)는 그대로 5xx 다
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
class BackChannelLogoutErrorFilter implements WebFilter {

    static final String PATH_PREFIX = "/logout/connect/back-channel/";
    private static final byte[] BODY = "{\"error\":\"invalid_request\",\"error_description\":\"malformed logout token\"}"
            .getBytes(StandardCharsets.UTF_8);

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, WebFilterChain chain) {
        if (!exchange.getRequest().getPath().value().startsWith(PATH_PREFIX)) {
            return chain.filter(exchange);
        }
        return chain.filter(exchange).onErrorResume(BackChannelLogoutErrorFilter::malformedToken, e -> {
            if (exchange.getResponse().isCommitted()) {
                return Mono.error(e);
            }
            exchange.getResponse().setStatusCode(HttpStatus.BAD_REQUEST);
            exchange.getResponse().getHeaders().setContentType(MediaType.APPLICATION_JSON);
            return exchange.getResponse().writeWith(Mono.just(exchange.getResponse().bufferFactory().wrap(BODY)));
        });
    }

    private static boolean malformedToken(Throwable error) {
        if (!(error instanceof AuthenticationServiceException)) {
            return false;
        }
        for (Throwable cause = error.getCause(); cause != null; cause = cause.getCause()) {
            if (cause instanceof IllegalArgumentException) {
                return true;
            }
        }
        return false;
    }
}
