package com.klmin.commerce.orderservice.common.resilience;

import org.springframework.boot.context.properties.bind.DefaultValue;

import java.time.Duration;

/**
 * 서비스 간 동기 호출의 서킷 브레이커 설정 (ADR 0016 보완). 호출마다 자기 설정 아래 {@code circuit-breaker} 로 둔다.
 *
 * @param enabled                  끄면 회로 없이 바로 부른다
 * @param failureRateThreshold     최근 호출 중 실패(타임아웃·연결 실패·5xx) 비율이 이 % 이상이면 연다
 * @param slidingWindowSize        비율을 보는 최근 호출 수
 * @param minimumNumberOfCalls     이만큼 호출이 쌓이기 전에는 열지 않는다
 * @param waitDurationInOpenState  열린 뒤 이만큼 지나면 반열림(시험 호출)
 * @param permittedCallsInHalfOpen 반열림에서 시험으로 보내는 호출 수
 */
public record CircuitBreakerSettings(@DefaultValue("true") boolean enabled,
                                     @DefaultValue("50") float failureRateThreshold,
                                     @DefaultValue("20") int slidingWindowSize,
                                     @DefaultValue("10") int minimumNumberOfCalls,
                                     @DefaultValue("10s") Duration waitDurationInOpenState,
                                     @DefaultValue("3") int permittedCallsInHalfOpen) {
}
