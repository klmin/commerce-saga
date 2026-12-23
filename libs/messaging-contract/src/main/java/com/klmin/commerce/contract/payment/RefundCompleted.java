package com.klmin.commerce.contract.payment;

import java.util.UUID;

/**
 * 이벤트(payment.events): PG 환불이 끝났다 (ADR 0045).
 *
 * @param cancellationId 부분 취소·반품의 취소 건 id. 주문 전체 취소(결제 전체 환불)면 null
 */
public record RefundCompleted(UUID orderId, UUID cancellationId, long amount) {

    public static final String TYPE = "RefundCompleted";
}
