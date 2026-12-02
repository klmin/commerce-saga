package com.klmin.commerce.paymentservice.payment.application.port.in;

import java.util.UUID;

/** 부분 환불 요청 (ADR 0024). amount > 0 은 리스너가 먼저 검사한다 */
public record RefundPaymentPartiallyCommand(UUID orderId, UUID cancellationId, long amount) {
}
