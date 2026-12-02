package com.klmin.commerce.orderservice.common.resilience;

import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 서비스 간 동기 호출에 거는 서킷 브레이커를 만든다 (ADR 0016 보완). 서킷 브레이커는 실패를 판단하지 않는다. 상대가 계속
 * 실패하면 매 요청 타임아웃만큼 기다리지 않게 바로 실패를 돌려줄 뿐이고, 그다음 처리(503 이냐, 확인을 건너뛰냐)는
 * 호출하는 어댑터가 정한다.
 * <p>
 * 상태는 {@code order_http_client_circuit_state{client}} 게이지로 낸다 (0 닫힘, 1 열림, 2 반열림).
 */
public final class HttpClientCircuitBreakers {

    private static final Logger log = LoggerFactory.getLogger(HttpClientCircuitBreakers.class);

    private HttpClientCircuitBreakers() {
    }

    public static CircuitBreaker create(String client, CircuitBreakerSettings settings, MeterRegistry meterRegistry) {
        CircuitBreaker circuitBreaker = CircuitBreaker.of(client, CircuitBreakerConfig.custom()
                .failureRateThreshold(settings.failureRateThreshold())
                .slidingWindowType(CircuitBreakerConfig.SlidingWindowType.COUNT_BASED)
                .slidingWindowSize(settings.slidingWindowSize())
                .minimumNumberOfCalls(settings.minimumNumberOfCalls())
                .waitDurationInOpenState(settings.waitDurationInOpenState())
                .permittedNumberOfCallsInHalfOpenState(settings.permittedCallsInHalfOpen())
                .automaticTransitionFromOpenToHalfOpenEnabled(false)
                .build());
        circuitBreaker.getEventPublisher().onStateTransition(e ->
                log.warn("{} 호출 서킷 브레이커 상태 변경: {}", client, e.getStateTransition()));
        Gauge.builder("order_http_client_circuit_state", circuitBreaker, cb -> switch (cb.getState()) {
                    case CLOSED, DISABLED, METRICS_ONLY -> 0;
                    case OPEN, FORCED_OPEN -> 1;
                    case HALF_OPEN -> 2;
                })
                .tag("client", client)
                .description("서비스 간 동기 호출 서킷 브레이커 (0 닫힘, 1 열림, 2 반열림)")
                .register(meterRegistry);
        return circuitBreaker;
    }
}
