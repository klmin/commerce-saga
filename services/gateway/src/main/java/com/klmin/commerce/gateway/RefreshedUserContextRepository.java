package com.klmin.commerce.gateway;

import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.web.server.context.ServerSecurityContextRepository;
import org.springframework.security.web.server.context.WebSessionServerSecurityContextRepository;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

/**
 * 토큰 갱신 뒤 새 ID 토큰으로 다시 만든 로그인 사용자를 세션에 넣되 <b>세션 id 는 바꾸지 않는다</b> (ADR 0031).
 * 기본 {@link WebSessionServerSecurityContextRepository} 는 저장할 때마다 세션 id 를 바꾼다(로그인 때의 세션 고정 방지).
 * 갱신 때 바꾸면 같은 세션의 다른 요청(쿠키는 옛 id)이 세션 저장소에서 새 토큰을 찾지 못해 옛 refresh token 으로 갱신하고,
 * SAS 가 그것을 재사용으로 보고 로그인을 끊는다. 갱신은 같은 사용자의 토큰을 바꿀 뿐이라 세션 고정과 상관이 없다.
 * 로그인(oauth2Login)은 Spring Security 기본 저장소 그대로라 세션 id 를 바꾼다
 */
final class RefreshedUserContextRepository implements ServerSecurityContextRepository {

    private final WebSessionServerSecurityContextRepository delegate = new WebSessionServerSecurityContextRepository();

    @Override
    public Mono<Void> save(ServerWebExchange exchange, SecurityContext context) {
        return exchange.getSession().doOnNext(session -> {
            if (context == null) {
                session.getAttributes().remove(WebSessionServerSecurityContextRepository.DEFAULT_SPRING_SECURITY_CONTEXT_ATTR_NAME);
            } else {
                session.getAttributes().put(WebSessionServerSecurityContextRepository.DEFAULT_SPRING_SECURITY_CONTEXT_ATTR_NAME, context);
            }
        }).then();
    }

    @Override
    public Mono<SecurityContext> load(ServerWebExchange exchange) {
        return delegate.load(exchange);
    }
}
