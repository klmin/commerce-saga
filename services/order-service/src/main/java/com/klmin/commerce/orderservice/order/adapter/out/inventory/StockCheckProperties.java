package com.klmin.commerce.orderservice.order.adapter.out.inventory;

import com.klmin.commerce.orderservice.common.resilience.CircuitBreakerSettings;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * 주문 전 재고 확인 (ADR 0025). 주소·연결/응답 타임아웃은 {@code spring.http.serviceclient.inventory}.
 *
 * @param enabled        끄면 확인하지 않고 늘 Saga 에 맡긴다
 * @param circuitBreaker 계속 실패하면 회로를 열어 inventory 를 부르지 않고 바로 "확인 못 함"(주문은 받는다)
 */
@ConfigurationProperties("order.stock-check")
record StockCheckProperties(@DefaultValue("true") boolean enabled,
                            @DefaultValue CircuitBreakerSettings circuitBreaker) {
}
