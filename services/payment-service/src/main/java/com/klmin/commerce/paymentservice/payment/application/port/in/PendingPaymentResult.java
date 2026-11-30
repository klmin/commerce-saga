package com.klmin.commerce.paymentservice.payment.application.port.in;

import java.util.UUID;

/**
 * 보정 대상 결제.
 *
 * @param traceparent 결제를 마지막으로 바꾼 처리의 trace 문맥 (W3C). 없으면 null. 보정을 같은 trace 에 잇는다 (ADR 0022)
 */
public record PendingPaymentResult(UUID orderId, String traceparent) {
}
