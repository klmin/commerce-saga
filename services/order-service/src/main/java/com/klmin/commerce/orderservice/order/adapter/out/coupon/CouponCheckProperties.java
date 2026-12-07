package com.klmin.commerce.orderservice.order.adapter.out.coupon;

import com.klmin.commerce.orderservice.common.resilience.CircuitBreakerSettings;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * 주문 전 쿠폰 확인 (ADR 0030). 주소·연결/응답 타임아웃은 {@code spring.http.serviceclient.coupon}.
 *
 * @param enabled        끄면 확인하지 않고 늘 Saga 쿠폰 단계에 맡긴다
 * @param circuitBreaker 계속 실패하면 회로를 열어 coupon 을 부르지 않고 바로 "확인 못 함"(주문은 받는다)
 */
@ConfigurationProperties("order.coupon-check")
record CouponCheckProperties(@DefaultValue("true") boolean enabled,
                             @DefaultValue CircuitBreakerSettings circuitBreaker) {
}
