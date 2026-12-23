package com.klmin.commerce.contract.payment;

import java.util.UUID;

/**
 * 이벤트(payment.events): PG 가 환불을 영구 거절해 재시도를 멈췄다 (ADR 0045). 운영자가 다시 시도하면 {@link RefundStarted} 가 또 온다.
 *
 * @param reason PG 거절 사유. 운영자용이라 사용자에게 그대로 보이지 않는다
 * @param cancellationId 부분 취소·반품의 취소 건 id. 주문 전체 취소(결제 전체 환불)면 null
 */
public record RefundFailed(UUID orderId, UUID cancellationId, long amount, String reason) {

    public static final String TYPE = "RefundFailed";
}
