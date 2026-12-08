package com.klmin.commerce.orderservice.order.adapter.out.coupon;

import com.klmin.commerce.orderservice.order.application.port.out.CouponCheckPort.CouponCheck;
import com.sun.net.httpserver.HttpServer;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.http.client.autoconfigure.HttpClientAutoConfiguration;
import org.springframework.boot.http.client.autoconfigure.imperative.ImperativeHttpClientAutoConfiguration;
import org.springframework.boot.http.client.autoconfigure.service.HttpServiceClientPropertiesAutoConfiguration;
import org.springframework.boot.restclient.autoconfigure.RestClientAutoConfiguration;
import org.springframework.boot.restclient.autoconfigure.service.HttpServiceClientAutoConfiguration;
import org.springframework.boot.test.util.TestPropertyValues;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * coupon-service 를 JDK HttpServer 로 흉내 내 주문 전 쿠폰 확인을 본다 (ADR 0030). 요청 토큰을 그대로 싣고, 확인하지 못하면
 * (토큰 없음·4xx·5xx·타임아웃·회로 열림) 예외가 아니라 empty(= 건너뛰고 Saga 에 맡김)이고, 건너뛴 이유를 센다
 */
class CouponCheckHttpAdapterTest {

    static final UUID USER = UUID.fromString("01900000-0000-7000-8001-000000000001");
    static final UUID OTHER = UUID.fromString("01900000-0000-7000-8001-000000000002");
    static final UUID USER_COUPON = UUID.fromString("01900000-0000-7000-8009-000000000001");

    private final AtomicReference<String> path = new AtomicReference<>();
    private final AtomicReference<String> authorization = new AtomicReference<>();
    private final AtomicInteger requests = new AtomicInteger();
    private HttpServer server;
    private AnnotationConfigApplicationContext context;

    private String start(int status, String body, long delayMillis) throws IOException {
        server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
        server.createContext("/coupons", exchange -> {
            requests.incrementAndGet();
            path.set(exchange.getRequestURI().getPath() + "?" + exchange.getRequestURI().getQuery());
            authorization.set(exchange.getRequestHeaders().getFirst("Authorization"));
            try {
                Thread.sleep(delayMillis);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(status, bytes.length);
            exchange.getResponseBody().write(bytes);
            exchange.close();
        });
        server.start();
        return "http://localhost:" + server.getAddress().getPort();
    }

    private CouponCheckHttpAdapter adapter(String baseUrl, Duration timeout, int minimumCalls, boolean enabled) {
        context = new AnnotationConfigApplicationContext();
        TestPropertyValues.of(
                "spring.http.serviceclient.coupon.base-url=" + baseUrl,
                "spring.http.serviceclient.coupon.connect-timeout=" + timeout.toMillis() + "ms",
                "spring.http.serviceclient.coupon.read-timeout=" + timeout.toMillis() + "ms",
                "order.coupon-check.enabled=" + enabled,
                "order.coupon-check.circuit-breaker.sliding-window-size=" + Math.max(minimumCalls, 2),
                "order.coupon-check.circuit-breaker.minimum-number-of-calls=" + minimumCalls,
                "order.coupon-check.circuit-breaker.wait-duration-in-open-state=1m").applyTo(context);
        context.register(Wiring.class);
        context.refresh();
        return context.getBean(CouponCheckHttpAdapter.class);
    }

    private CouponCheckHttpAdapter adapter(String baseUrl) {
        return adapter(baseUrl, Duration.ofSeconds(2), 10, true);
    }

    private static void signedIn(UUID user) {
        Jwt jwt = Jwt.withTokenValue("token-" + user).header("alg", "none").subject(user.toString()).build();
        SecurityContextHolder.getContext().setAuthentication(new JwtAuthenticationToken(jwt));
    }

    private double skipped(String reason) {
        return context.getBean(MeterRegistry.class).get("order_coupon_check_skipped_total").tag("reason", reason)
                .counter().count();
    }

    @Configuration(proxyBeanMethods = false)
    @ImportAutoConfiguration({HttpClientAutoConfiguration.class, ImperativeHttpClientAutoConfiguration.class,
            HttpServiceClientPropertiesAutoConfiguration.class, RestClientAutoConfiguration.class,
            HttpServiceClientAutoConfiguration.class})
    @Import({CouponApiConfig.class, CouponCheckHttpAdapter.class})
    static class Wiring {

        @Bean
        MeterRegistry meterRegistry() {
            return new SimpleMeterRegistry();
        }
    }

    @AfterEach
    void stop() {
        SecurityContextHolder.clearContext();
        if (server != null) {
            server.stop(0);
        }
        if (context != null) {
            context.close();
        }
    }

    // 요청 토큰을 그대로 싣고 할인액·주문 총액을 묻는다
    @Test
    void relaysToken_andReadsResult() throws Exception {
        signedIn(USER);
        var adapter = adapter(start(200, "{\"usable\":false,\"reason\":\"DISCOUNT_MISMATCH\"}", 0));

        assertThat(adapter.check(USER, USER_COUPON, 2_500, 12_000))
                .contains(new CouponCheck(false, "DISCOUNT_MISMATCH"));
        assertThat(authorization.get()).isEqualTo("Bearer token-" + USER);
        assertThat(path.get()).startsWith("/coupons/mine/" + USER_COUPON + "/usability?")
                .contains("discountAmount=2500").contains("orderAmount=12000");
    }

    @Test
    void usable() throws Exception {
        signedIn(USER);
        var adapter = adapter(start(200, "{\"usable\":true,\"reason\":null}", 0));

        assertThat(adapter.check(USER, USER_COUPON, 3_000, 12_000)).contains(new CouponCheck(true, null));
    }

    // 토큰이 없거나 토큰 사용자와 주문 사용자가 다르면 부르지 않는다
    @Test
    void noTokenOrOtherUser_isSkipped_withoutCall() throws Exception {
        var adapter = adapter(start(200, "{\"usable\":true}", 0));

        assertThat(adapter.check(USER, USER_COUPON, 3_000, 12_000)).isEmpty();
        signedIn(OTHER);
        assertThat(adapter.check(USER, USER_COUPON, 3_000, 12_000)).isEmpty();
        assertThat(requests.get()).isZero();
        assertThat(skipped("no_token")).isEqualTo(2);
    }

    @Test
    void serverErrorOrClientErrorOrBadBody_isSkipped_notThrown() throws Exception {
        signedIn(USER);
        var adapter = adapter(start(500, "{}", 0));
        assertThat(adapter.check(USER, USER_COUPON, 3_000, 12_000)).isEmpty();
        stop();

        signedIn(USER);
        adapter = adapter(start(400, "{}", 0));
        assertThat(adapter.check(USER, USER_COUPON, 3_000, 12_000)).isEmpty();
        stop();

        signedIn(USER);
        adapter = adapter(start(200, "{\"usable\":false}", 0));
        assertThat(adapter.check(USER, USER_COUPON, 3_000, 12_000)).isEmpty();
        assertThat(skipped("error")).isEqualTo(1);
    }

    @Test
    void timeout_isSkipped() throws Exception {
        signedIn(USER);
        var adapter = adapter(start(200, "{\"usable\":true}", 1_500), Duration.ofMillis(300), 10, true);

        assertThat(adapter.check(USER, USER_COUPON, 3_000, 12_000)).isEmpty();
        assertThat(skipped("error")).isEqualTo(1);
    }

    // 계속 실패하면 회로가 열려 coupon 을 부르지 않고 바로 건너뛴다
    @Test
    void circuitOpens_afterFailures_andStopsCalling() throws Exception {
        signedIn(USER);
        var adapter = adapter(start(500, "{}", 0), Duration.ofSeconds(2), 2, true);

        adapter.check(USER, USER_COUPON, 3_000, 12_000);
        adapter.check(USER, USER_COUPON, 3_000, 12_000);
        assertThat(adapter.circuitState()).isEqualTo(CircuitBreaker.State.OPEN);

        assertThat(adapter.check(USER, USER_COUPON, 3_000, 12_000)).isEmpty();
        assertThat(requests.get()).isEqualTo(2);
        assertThat(skipped("circuit_open")).isEqualTo(1);
    }

    @Test
    void disabled_isSkipped_withoutCall() throws Exception {
        signedIn(USER);
        var adapter = adapter(start(200, "{\"usable\":true}", 0), Duration.ofSeconds(2), 10, false);

        assertThat(adapter.check(USER, USER_COUPON, 3_000, 12_000)).isEmpty();
        assertThat(requests.get()).isZero();
        assertThat(skipped("disabled")).isEqualTo(1);
    }
}
