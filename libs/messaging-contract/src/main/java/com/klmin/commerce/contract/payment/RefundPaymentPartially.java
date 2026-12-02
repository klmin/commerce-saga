package com.klmin.commerce.contract.payment;

import java.util.UUID;

/**
 * 커맨드(order -> payment, 완료된 주문의 부분 취소): 이 취소 건만큼 결제를 부분 환불하라 (ADR 0024).
 * {@link CancelPayment}(결제를 통째로 취소)와 달리 금액만큼만 돌려준다. 금액은 order 가 정해 보낸다(현금 먼저).
 * 같은 취소 건(cancellationId)이 여러 번 와도 한 번만 환불하고 항상 {@link PaymentPartiallyRefunded} 로 응답한다.
 *
 * @param cancellationId 주문의 취소 건 id (UUIDv7). 응답에 그대로 돌려준다
 * @param amount         환불할 현금 금액 (> 0)
 */
public record RefundPaymentPartially(UUID orderId, UUID cancellationId, long amount) {

    public static final String TYPE = "RefundPaymentPartially";
}
