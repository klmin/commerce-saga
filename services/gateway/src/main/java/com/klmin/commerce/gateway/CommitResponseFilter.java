package com.klmin.commerce.gateway;

import org.springframework.core.Ordered;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebFilter;
import org.springframework.web.server.WebFilterChain;
import reactor.core.publisher.Mono;

/**
 * 본문 없이 끝난 응답(리다이렉트 등)을 필터 체인 안에서 내보낸다 (ADR 0036 결정 2).
 * <p>
 * Spring 은 핸들러가 본문을 쓰지 않고 끝나면 체인과 오류 처리기가 모두 끝난 뒤에 응답을 내보낸다. 세션은 그때 저장되므로
 * 로그인 시작(인가 요청을 세션에 두고 SAS 로 리다이렉트)에서 Redis 쓰기가 실패하면 오류 처리기를 거치지 못하고 500 이 된다.
 * 여기서 먼저 내보내면 그 실패가 {@link SessionStoreUnavailableHandler} 로 가 503 이 된다. 이미 나간 응답에는 아무것도 하지 않는다
 */
@Component
class CommitResponseFilter implements WebFilter, Ordered {

    @Override
    public int getOrder() {
        // 다른 필터가 모두 끝난 뒤 (TrustedForwardedHeadersFilter 바로 안쪽)
        return Ordered.HIGHEST_PRECEDENCE + 1;
    }

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, WebFilterChain chain) {
        return chain.filter(exchange).then(Mono.defer(() -> exchange.getResponse().isCommitted()
                ? Mono.empty()
                : exchange.getResponse().setComplete()));
    }
}
