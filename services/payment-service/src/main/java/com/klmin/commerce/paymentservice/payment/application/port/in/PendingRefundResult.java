package com.klmin.commerce.paymentservice.payment.application.port.in;

import java.util.UUID;

/**
 * PG 부분 환불이 남은 환불.
 *
 * @param traceparent 환불을 요청한 처리의 trace 문맥 (W3C). 없으면 null (ADR 0022)
 */
public record PendingRefundResult(UUID refundId, UUID orderId, String traceparent) {
}
