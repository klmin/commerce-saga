package com.klmin.commerce.contract.payment;

import java.util.UUID;

/**
 * 이벤트(payment.events): 환불을 시작했다 (ADR 0045). 승인된 결제에 취소 요청이 왔거나, 취소 뒤 늦은 승인이 확인됐거나,
 * 부분 환불을 기록했거나, 운영자가 실패한 환불을 다시 시도할 때 낸다. PG 환불은 아직이다.
 *
 * @param cancellationId 부분 취소·반품의 취소 건 id. 주문 전체 취소(결제 전체 환불)면 null
 */
public record RefundStarted(UUID orderId, UUID cancellationId, long amount) {

    public static final String TYPE = "RefundStarted";
}
