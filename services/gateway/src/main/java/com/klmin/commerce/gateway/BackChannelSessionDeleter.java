package com.klmin.commerce.gateway;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.client.oidc.authentication.logout.OidcLogoutToken;
import org.springframework.security.oauth2.client.oidc.server.session.ReactiveOidcSessionRegistry;
import org.springframework.security.web.server.WebFilterExchange;
import org.springframework.security.web.server.authentication.logout.ServerLogoutHandler;
import org.springframework.session.ReactiveSessionRepository;
import org.springframework.session.Session;
import reactor.core.publisher.Mono;

/**
 * 검증된 logout token(OIDC Back-Channel Logout, ADR 0034)에 맞는 Gateway 세션을 세션 저장소에서 바로 지운다.
 * Spring 의 기본 처리기는 세션마다 그 쿠키를 실어 자기 {@code /logout} 을 HTTP 로 다시 부르는데, 쿠키 이름·주소·CSRF 를 맞춰야 하고
 * 앞단 뒤에서는 자기 주소가 분명하지 않다. 세션 안의 토큰도 함께 사라지므로 그 브라우저의 다음 API 는 401 이다
 */
class BackChannelSessionDeleter implements ServerLogoutHandler {

    private static final Logger log = LoggerFactory.getLogger(BackChannelSessionDeleter.class);

    private final ReactiveOidcSessionRegistry registry;
    private final ReactiveSessionRepository<? extends Session> sessions;

    BackChannelSessionDeleter(ReactiveOidcSessionRegistry registry, ReactiveSessionRepository<? extends Session> sessions) {
        this.registry = registry;
        this.sessions = sessions;
    }

    @Override
    public Mono<Void> logout(WebFilterExchange exchange, Authentication authentication) {
        if (!(authentication.getPrincipal() instanceof OidcLogoutToken token)) {
            return Mono.empty();
        }
        return registry.removeSessionInformation(token)
                .concatMap(info -> sessions.deleteById(info.getSessionId()).thenReturn(1))
                .count()
                .doOnNext(count -> log.info("Back-Channel 로그아웃: Gateway 세션 {}개 삭제 (sub={})", count,
                        token.getSubject()))
                .then();
    }
}
