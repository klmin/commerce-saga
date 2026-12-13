package com.klmin.commerce.gateway;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.Ordered;
import org.springframework.http.HttpStatus;
import org.springframework.security.oauth2.core.OAuth2AuthorizationException;
import org.springframework.security.oauth2.core.OAuth2ErrorCodes;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebFilter;
import org.springframework.web.server.WebFilterChain;
import org.springframework.web.server.WebSession;
import reactor.core.publisher.Mono;

import java.util.Set;

/**
 * {@code TokenRelay} 가 토큰 갱신에 실패했을 때 API 가 500 이 되지 않게 한다. 실패를 둘로 나눈다.
 * <ul>
 *   <li><b>이 로그인을 더 쓸 수 없음</b>(refresh token 만료, 다른 화면의 SSO 로그아웃으로 인가 기록 삭제, 재사용 탐지 등,
 *       {@link #SIGNED_OUT}): BFF 세션을 끝내고 <b>401</b> (ADR 0017). Spring 은 세션의 토큰만 지우고 예외를 다시 던진다.
 *       SPA 는 다른 401 과 같이 로그인 시작 주소로 화면을 옮긴다(SSO 세션이 남아 있으면 화면 없이 다시 로그인된다)</li>
 *   <li><b>인증 서버가 잠시 답하지 못함</b>(그 밖: auth-service 가 Redis 를 다시 잡는 중이라 503 → {@code server_error} 등):
 *       세션을 그대로 두고 <b>503 + {@code Retry-After}</b> (ADR 0036). Spring 은 이때 세션의 토큰을 지우지 않으므로
 *       다음 요청이 같은 refresh token 으로 다시 갱신한다. 로그아웃으로 바꾸면 Redis 가 잠깐 멈춘 것만으로 로그인이 끝난다</li>
 * </ul>
 */
@Component
class RefreshFailureFilter implements WebFilter, Ordered {

    /** 다시 해도 같은 답이 오는 거절: 로그인을 다시 해야 한다 (RFC 6749 5.2) */
    static final Set<String> SIGNED_OUT = Set.of(OAuth2ErrorCodes.INVALID_GRANT, OAuth2ErrorCodes.INVALID_TOKEN,
            OAuth2ErrorCodes.INVALID_CLIENT, OAuth2ErrorCodes.UNAUTHORIZED_CLIENT, OAuth2ErrorCodes.ACCESS_DENIED,
            OAuth2ErrorCodes.INVALID_SCOPE);

    private static final Logger log = LoggerFactory.getLogger(RefreshFailureFilter.class);

    @Override
    public int getOrder() {
        // Spring Security(-100) 안쪽, 라우팅(핸들러) 바깥
        return 0;
    }

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, WebFilterChain chain) {
        return chain.filter(exchange).onErrorResume(OAuth2AuthorizationException.class, e -> {
            if (exchange.getResponse().isCommitted()) {
                return Mono.error(e);
            }
            String code = e.getError().getErrorCode();
            if (!SIGNED_OUT.contains(code)) {
                log.warn("BFF 토큰 갱신을 인증 서버가 잠시 받지 못함({}), 세션을 두고 503", code);
                return SessionStoreUnavailableHandler.respond(exchange);
            }
            log.info("BFF 토큰 갱신 실패({}), 세션을 끝내고 401", code);
            exchange.getResponse().setStatusCode(HttpStatus.UNAUTHORIZED);
            return exchange.getSession().flatMap(WebSession::invalidate)
                    .then(exchange.getResponse().setComplete());
        });
    }
}
