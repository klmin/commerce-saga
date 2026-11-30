package com.klmin.commerce.orderservice.order.application.port.in;

import java.util.UUID;

/**
 * 단계 타임아웃이 지났을 수 있는 Saga.
 *
 * @param traceparent Saga 를 마지막으로 바꾼 처리의 trace 문맥 (W3C). 없으면 null. 재전송을 같은 trace 에 잇는다 (ADR 0022)
 */
public record StuckSagaResult(UUID orderId, String traceparent) {
}
