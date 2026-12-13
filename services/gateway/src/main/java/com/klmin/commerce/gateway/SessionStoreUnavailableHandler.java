package com.klmin.commerce.gateway;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.Ordered;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.server.reactive.ServerHttpResponse;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebExceptionHandler;
import reactor.core.publisher.Mono;

import java.nio.charset.StandardCharsets;
import java.util.List;

/**
 * 세션 저장소(Redis)를 쓸 수 없을 때 500 대신 <b>503 + {@code Retry-After: 5}</b> 로 답한다 (ADR 0036 결정 2).
 * <p>
 * 로그인한 요청은 쿠키로 세션을 읽어야 하고, 로그인 시작·콜백·로그아웃은 세션에 써야 한다. Redis 가 멈추거나(재시작·AOF 를 읽는 중)
 * 메모리가 차서({@code noeviction}) 그 읽기·쓰기가 실패하면 여기로 온다. 세션을 끝내지 않고 쿠키도 건드리지 않으므로 Redis 가
 * 돌아오면 다음 요청이 그대로 이어진다. 화면은 503 이면 로그인을 시작하지 않고 "잠시 후 다시"를 보여 준다({@code packages/bff}).
 * <p>
 * 본문은 API(fetch)면 Problem Details, 브라우저가 화면으로 연 주소({@code Accept: text/html}, 로그인 시작·콜백·로그아웃 폼)면
 * 짧은 안내 HTML. 세션 쿠키가 없는 요청(비로그인 상품 조회)은 Redis 를 읽지 않아 여기 오지 않고, rate limit 은 Redis 오류면 통과시킨다.
 * <p>
 * Boot 의 오류 처리기(-1)보다 먼저 본다. 세션 쓰기 실패는 응답을 내보내기 직전에 나고 Spring 이 응답을 "아직 안 나감"으로
 * 되돌리므로 여기서 503 을 쓸 수 있다. 본문 없이 끝나는 응답(리다이렉트)은 {@link CommitResponseFilter} 가 체인 안에서 내보내
 * 여기로 오게 한다
 */
@Component
class SessionStoreUnavailableHandler implements WebExceptionHandler, Ordered {

    static final String PROBLEM_TYPE = "urn:commerce-saga:problem:session-store-unavailable";
    static final String RETRY_AFTER_SECONDS = "5";

    private static final Logger log = LoggerFactory.getLogger(SessionStoreUnavailableHandler.class);
    private static final String DETAIL = "로그인 정보를 잠시 확인할 수 없습니다. 잠시 후 다시 시도해 주세요.";
    private static final byte[] PROBLEM = ("""
            {"type":"%s","title":"Service Unavailable","status":503,"detail":"%s"}"""
            .formatted(PROBLEM_TYPE, DETAIL)).getBytes(StandardCharsets.UTF_8);
    private static final byte[] PAGE = ("""
            <!doctype html>
            <html lang="ko"><head><meta charset="utf-8"><title>잠시 후 다시 시도해 주세요</title></head>
            <body><p>%s</p></body></html>
            """.formatted(DETAIL)).getBytes(StandardCharsets.UTF_8);

    private final Counter unavailable;

    SessionStoreUnavailableHandler(MeterRegistry meters) {
        this.unavailable = Counter.builder("gateway.session.store.unavailable")
                .description("세션 저장소(Redis) 오류로 503 을 낸 요청 (ADR 0036)")
                .register(meters);
    }

    @Override
    public int getOrder() {
        return -2;
    }

    @Override
    public Mono<Void> handle(ServerWebExchange exchange, Throwable error) {
        ServerHttpResponse response = exchange.getResponse();
        if (!RedisUnavailable.matches(error) || response.isCommitted()) {
            return Mono.error(error);
        }
        unavailable.increment();
        log.warn("세션 저장소(Redis)를 쓸 수 없어 503: {} {} ({})", exchange.getRequest().getMethod(),
                exchange.getRequest().getPath().value().replaceAll("[\r\n]", "_"), rootMessage(error));
        return respond(exchange);
    }

    /**
     * 503 + {@code Retry-After} 로 "잠시 후 다시"를 답한다. 세션·쿠키는 건드리지 않는다.
     * 인증 서버가 토큰 갱신에 잠시 답하지 못한 경우({@link RefreshFailureFilter})도 화면에는 같은 일이라 같이 쓴다
     */
    static Mono<Void> respond(ServerWebExchange exchange) {
        ServerHttpResponse response = exchange.getResponse();
        boolean page = wantsPage(exchange.getRequest().getHeaders().getAccept());
        // 프록시하던 응답의 헤더가 남아 있을 수 있다. 보안 헤더·쿠키는 내보낼 때 다시 붙는다
        response.getHeaders().clear();
        response.setStatusCode(HttpStatus.SERVICE_UNAVAILABLE);
        response.getHeaders().set(HttpHeaders.RETRY_AFTER, RETRY_AFTER_SECONDS);
        response.getHeaders().setCacheControl("no-store");
        response.getHeaders().setContentType(page ? new MediaType(MediaType.TEXT_HTML, StandardCharsets.UTF_8)
                : MediaType.APPLICATION_PROBLEM_JSON);
        return response.writeWith(Mono.fromSupplier(() -> response.bufferFactory().wrap(page ? PAGE : PROBLEM)));
    }

    private static boolean wantsPage(List<MediaType> accept) {
        return accept.stream().anyMatch(MediaType.TEXT_HTML::equalsTypeAndSubtype);
    }

    private static String rootMessage(Throwable error) {
        Throwable root = error;
        for (int depth = 0; root.getCause() != null && root.getCause() != root && depth < 16; depth++) {
            root = root.getCause();
        }
        return root.getClass().getSimpleName() + ": " + root.getMessage();
    }
}
