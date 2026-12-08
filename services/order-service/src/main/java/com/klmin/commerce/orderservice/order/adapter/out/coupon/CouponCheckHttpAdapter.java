package com.klmin.commerce.orderservice.order.adapter.out.coupon;

import com.klmin.commerce.orderservice.common.resilience.HttpClientCircuitBreakers;
import com.klmin.commerce.orderservice.order.adapter.out.coupon.CouponApi.UsabilityResponse;
import com.klmin.commerce.orderservice.order.application.port.out.CouponCheckPort;
import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Component;

import java.util.Optional;
import java.util.UUID;

/**
 * coupon-service 에 쿠폰을 이 주문에 쓸 수 있는지 주문 전에 묻는다 (ADR 0030). 조회라 다시 시도하지 않는다(짧은 타임아웃, 기본 1초).
 * <p>
 * 사용자 쿠폰이라 지금 요청의 access token(이 서비스가 이미 검증한 토큰)을 그대로 싣는다. 토큰이 없거나 토큰 sub 가 주문
 * 사용자와 다르면 부르지 않는다. 토큰은 사용자 요청 안의 동기 호출에만 실리고 메시지·로그에는 남지 않는다.
 * <p>
 * 확인하지 못하면(타임아웃·연결 실패·4xx·5xx·응답 이상·회로 열림·토큰 없음) 예외 대신 empty(fail-open). 주문은 받고 쿠폰은
 * Saga 쿠폰 단계가 판단한다. 건너뛴 건수는 {@code order_coupon_check_skipped_total{reason}}
 * (circuit_open, error, no_token, disabled)
 */
@Component
@EnableConfigurationProperties(CouponCheckProperties.class)
class CouponCheckHttpAdapter implements CouponCheckPort {

    private static final Logger log = LoggerFactory.getLogger(CouponCheckHttpAdapter.class);

    private final CouponApi api;
    private final boolean enabled;
    private final boolean circuitBreakerEnabled;
    private final CircuitBreaker circuitBreaker;
    private final Counter skippedCircuitOpen;
    private final Counter skippedError;
    private final Counter skippedNoToken;
    private final Counter skippedDisabled;

    CouponCheckHttpAdapter(CouponApi api, CouponCheckProperties properties, MeterRegistry meterRegistry) {
        this.api = api;
        this.enabled = properties.enabled();
        this.circuitBreakerEnabled = properties.circuitBreaker().enabled();
        this.circuitBreaker = HttpClientCircuitBreakers.create(CouponApiConfig.GROUP, properties.circuitBreaker(),
                meterRegistry);
        this.skippedCircuitOpen = skipped(meterRegistry, "circuit_open");
        this.skippedError = skipped(meterRegistry, "error");
        this.skippedNoToken = skipped(meterRegistry, "no_token");
        this.skippedDisabled = skipped(meterRegistry, "disabled");
    }

    private static Counter skipped(MeterRegistry meters, String reason) {
        return Counter.builder("order_coupon_check_skipped_total").tag("reason", reason)
                .description("주문 전 쿠폰 확인을 건너뛰고 Saga 쿠폰 단계에 맡긴 수 (ADR 0030)").register(meters);
    }

    @Override
    public Optional<CouponCheck> check(UUID userId, UUID userCouponId, long discountAmount, long orderAmount) {
        if (!enabled) {
            skippedDisabled.increment();
            return Optional.empty();
        }
        Optional<String> token = currentToken(userId);
        if (token.isEmpty()) {
            skippedNoToken.increment();
            return Optional.empty();
        }
        String authorization = "Bearer " + token.get();
        try {
            UsabilityResponse response = circuitBreakerEnabled
                    ? circuitBreaker.executeSupplier(() -> fetch(authorization, userCouponId, discountAmount,
                    orderAmount))
                    : fetch(authorization, userCouponId, discountAmount, orderAmount);
            return Optional.of(new CouponCheck(response.usable(), response.usable() ? null : response.reason()));
        } catch (CallNotPermittedException e) {
            skippedCircuitOpen.increment();
            return Optional.empty();
        } catch (RuntimeException e) {
            skippedError.increment();
            log.warn("주문 전 쿠폰 확인 실패, 확인을 건너뛰고 Saga 에 맡김: {}", e.toString());
            return Optional.empty();
        }
    }

    private UsabilityResponse fetch(String authorization, UUID userCouponId, long discountAmount, long orderAmount) {
        UsabilityResponse response = api.usability(authorization, userCouponId, discountAmount, orderAmount);
        if (response == null || response.usable() == null
                || (!response.usable() && (response.reason() == null || response.reason().isBlank()))) {
            throw new IllegalStateException("bad coupon usability response");
        }
        return response;
    }

    // 지금 요청의 검증된 access token. 토큰 sub 가 주문 사용자와 같을 때만 (다른 사용자의 이름으로 묻지 않는다)
    private static Optional<String> currentToken(UUID userId) {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication != null && authentication.getPrincipal() instanceof Jwt jwt
                && userId.toString().equals(jwt.getSubject())) {
            return Optional.of(jwt.getTokenValue());
        }
        return Optional.empty();
    }

    CircuitBreaker.State circuitState() {
        return circuitBreaker.getState();
    }
}
