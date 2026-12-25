package com.klmin.commerce.gateway;

import java.util.List;
import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.cloud.gateway.filter.ratelimit.RedisRateLimiter;
import org.springframework.http.HttpCookie;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseCookie;
import org.springframework.http.server.reactive.ServerHttpRequest;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

/**
 * 사용자 화면의 방문 기록과 관리자용 하루 방문자 수 (ADR 0048). {@link MeController} 처럼 서비스로 넘기지 않고 Gateway 가 답한다:
 * 로그인하지 않은 브라우저를 쿠키로 알아보는 것은 BFF 의 일이고, 서비스로는 쿠키를 넘기지 않는다.
 * <p>
 * 브라우저는 쿠키 {@code VISIT_ID}(무작위 UUID)로 구분한다. 한국 시간 자정에 사라져 여러 날의 방문을 잇지 않고, 이 경로에만 실린다.
 * 회원·IP 와 엮어 저장하지 않는다
 */
@RestController
class VisitsController {

    static final String PATH = "/api/visits";
    static final String COOKIE = "VISIT_ID";
    static final int RECENT_DAYS = 30;

    /** 스스로 밝히는 검색 로봇·점검 도구. 화면을 실행하지 않는 로봇은 애초에 여기를 부르지 않는다 */
    private static final Pattern BOT =
            Pattern.compile("bot|crawl|spider|slurp|headless|lighthouse|preview|monitor", Pattern.CASE_INSENSITIVE);

    private final DailyVisitors visitors;
    private final RedisRateLimiter rateLimiter;
    private final ClientIpResolver clientIp;
    private final boolean cookieSecure;

    VisitsController(
            DailyVisitors visitors,
            RedisRateLimiter rateLimiter,
            ClientIpResolver clientIp,
            @Value("${gateway.bff.cookie-secure:true}") boolean cookieSecure) {
        this.visitors = visitors;
        this.rateLimiter = rateLimiter;
        this.clientIp = clientIp;
        this.cookieSecure = cookieSecure;
        // 라우트를 거치지 않으므로 필터 대신 직접 건다. 로그인 없이 Redis 에 쓰는 주소라 IP 별로 막는다
        rateLimiter
                .getConfig()
                .put(PATH, new RedisRateLimiter.Config().setReplenishRate(5).setBurstCapacity(20));
    }

    @PostMapping(PATH)
    @ResponseStatus(HttpStatus.NO_CONTENT)
    Mono<Void> visit(ServerWebExchange exchange) {
        ServerHttpRequest request = exchange.getRequest();
        if (bot(request.getHeaders().getFirst(HttpHeaders.USER_AGENT))) {
            return Mono.empty();
        }
        String visitorId = visitorId(request.getCookies().getFirst(COOKIE));
        return rateLimiter
                .isAllowed(PATH, "ip:" + clientIp.resolve(request))
                .filter(limit -> limit.isAllowed())
                .switchIfEmpty(Mono.error(() -> new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS)))
                .then(visitors.record(visitorId))
                .then(Mono.fromRunnable(() -> exchange.getResponse().addCookie(cookie(visitorId))));
    }

    /** ADMIN 역할은 {@link GatewaySecurityConfig} 의 {@code /api/admin/**} */
    @GetMapping("/api/admin/visitors")
    Mono<Visitors> recent() {
        return visitors.recent(RECENT_DAYS).map(Visitors::new);
    }

    private ResponseCookie cookie(String visitorId) {
        return ResponseCookie.from(COOKIE, visitorId)
                .path(PATH)
                .maxAge(visitors.untilTomorrow())
                .httpOnly(true)
                .secure(cookieSecure)
                .sameSite("Lax")
                .build();
    }

    private static boolean bot(String userAgent) {
        return userAgent == null
                || userAgent.isBlank()
                || BOT.matcher(userAgent).find();
    }

    /** 우리가 준 모양(UUID)이 아니면 새로 만든다 */
    private static String visitorId(HttpCookie cookie) {
        if (cookie != null) {
            try {
                return UUID.fromString(cookie.getValue()).toString();
            } catch (IllegalArgumentException e) {
                // 아래에서 새로 만든다
            }
        }
        return UUID.randomUUID().toString();
    }

    /** @param days 오래된 날부터, 마지막이 오늘 */
    record Visitors(List<DailyVisitors.Day> days) {}
}
