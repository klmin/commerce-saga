package com.klmin.commerce.paymentservice.payment.domain;

public enum PaymentStatus {
    /** PG 승인 */
    APPROVED,
    /** PG 거절 (돈이 나가지 않음) */
    DECLINED,
    /** PG 응답 타임아웃. 승인됐을 수 있어 PG 조회로 확정할 때까지 응답하지 않는다 (ADR 0007) */
    UNKNOWN,
    /** 결제 전에 주문 쪽이 취소함 (돈이 나가지 않음). 늦게 온 Pay 는 결제하지 않는다 */
    CANCELLED,
    /** 승인 후 주문 쪽 취소로 PG 환불까지 끝남 */
    REFUNDED,
    /** 승인 후 주문 쪽 취소로 환불해야 하는데 PG 가 영구 거절함. 운영자가 다시 시도할 때까지 멈춘다 (ADR 0045) */
    REFUND_FAILED
}
