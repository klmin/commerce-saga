package com.klmin.commerce.orderservice.order.domain;

/** 주문이 보는 환불 상태 (ADR 0045). 결제 서비스가 알린 사실의 사본이고, 주문 상태·취소 건 상태와 따로 움직인다 */
public enum RefundStatus {
    /** 환불을 시작했다. PG 결과는 아직 */
    PENDING,
    /** PG 환불이 끝났다. 끝 상태라 뒤에 온 이벤트로 바뀌지 않는다 */
    REFUNDED,
    /** PG 가 거절했다. 운영자가 다시 시도하면 PENDING 으로 돌아간다 */
    FAILED
}
