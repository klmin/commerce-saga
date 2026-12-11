package com.klmin.commerce.authservice.common.web;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

/**
 * SSO 세션·로그인 실패 횟수를 두는 Redis 를 쓸 수 없을 때 500 대신 <b>503 + {@code Retry-After: 5}</b> 로 답한다 (ADR 0036 결정 2).
 * <p>
 * 로그인({@code POST /login})·{@code /oauth2/authorize}·기기 API 는 SSO 세션을 읽고 써야 하고, 로그인은 잠금(실패 횟수)을 확인해야 한다.
 * Redis 오류면 로그인을 통과시키지 않는다(fail-closed: 잠금을 확인할 수 없을 때 비밀번호 대입 길이 열리지 않게). 이것은 예외가
 * 그대로 올라오는 지금 동작이고, 여기서는 응답을 500 에서 503 으로 바꾸고 센다. 세션을 끝내지 않으므로 Redis 가 돌아오면 그대로 이어진다.
 * <p>
 * 세션은 Spring Session 필터가 요청 앞뒤로 읽고 쓰므로 그보다 바깥 필터에서 잡는다. 컨트롤러 안의 오류는 {@code GlobalExceptionHandler} 가
 * {@link #respondIfUnavailable} 로 같은 응답을 쓴다. 본문은 fetch(화면의 CSRF·기기 API)면 Problem Details, 브라우저가 연 주소({@code Accept: text/html},
 * 로그인 폼 제출·인가 요청)면 짧은 안내 HTML
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 1)
public class SessionStoreUnavailable extends OncePerRequestFilter {

    public static final String PROBLEM_TYPE = "urn:commerce-saga:problem:session-store-unavailable";
    public static final String RETRY_AFTER_SECONDS = "5";

    private static final Logger log = LoggerFactory.getLogger(SessionStoreUnavailable.class);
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

    SessionStoreUnavailable(MeterRegistry meters) {
        this.unavailable = Counter.builder("auth.session.store.unavailable")
                .description("세션 저장소(Redis) 오류로 503 을 낸 요청 (ADR 0036)")
                .register(meters);
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        try {
            chain.doFilter(request, response);
        } catch (ServletException | IOException | RuntimeException e) {
            if (!RedisUnavailable.matches(e) || response.isCommitted()) {
                throw e;
            }
            response(request, response, e);
        }
    }

    /** Redis 오류면 503 을 쓰고 true. 컨트롤러 안의 오류({@code GlobalExceptionHandler})도 이것으로 답한다 */
    public boolean respondIfUnavailable(Throwable error, HttpServletRequest request, HttpServletResponse response)
            throws IOException {
        if (!RedisUnavailable.matches(error) || response.isCommitted()) {
            return false;
        }
        response(request, response, error);
        return true;
    }

    private void response(HttpServletRequest request, HttpServletResponse response, Throwable error) throws IOException {
        unavailable.increment();
        // 경로는 요청이 정한 값이라 줄바꿈을 지워 남긴다(로그 줄 위조 방지)
        log.warn("세션 저장소(Redis)를 쓸 수 없어 503: {} {} ({})", request.getMethod(), request.getRequestURI().replaceAll("[\r\n]", "_"),
                rootMessage(error));
        boolean page = wantsPage(request.getHeader(HttpHeaders.ACCEPT));
        response.reset();
        response.setStatus(HttpStatus.SERVICE_UNAVAILABLE.value());
        response.setHeader(HttpHeaders.RETRY_AFTER, RETRY_AFTER_SECONDS);
        response.setHeader(HttpHeaders.CACHE_CONTROL, "no-store");
        response.setContentType(page ? "text/html;charset=UTF-8" : MediaType.APPLICATION_PROBLEM_JSON_VALUE);
        byte[] body = page ? PAGE : PROBLEM;
        response.setContentLength(body.length);
        response.getOutputStream().write(body);
        response.flushBuffer();
    }

    private static boolean wantsPage(String accept) {
        if (accept == null) {
            return false;
        }
        try {
            return MediaType.parseMediaTypes(accept).stream().anyMatch(MediaType.TEXT_HTML::equalsTypeAndSubtype);
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    private static String rootMessage(Throwable error) {
        Throwable root = error;
        for (int depth = 0; root.getCause() != null && root.getCause() != root && depth < 16; depth++) {
            root = root.getCause();
        }
        return root.getClass().getSimpleName() + ": " + root.getMessage();
    }
}
