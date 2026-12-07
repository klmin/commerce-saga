package com.klmin.commerce.orderservice.order.domain;

/** Saga 를 진행시키는 참여 서비스 응답 */
public enum SagaEventType {
    STOCK_RESERVED,
    STOCK_RESERVATION_FAILED,
    STOCK_RELEASED,
    POINT_USED,
    POINT_USE_FAILED,
    POINT_REFUNDED,
    PAYMENT_APPROVED,
    PAYMENT_FAILED,
    PAYMENT_CANCELLED,
    /** 완료 후 취소의 재고 반환 응답 (ADR 0020) */
    STOCK_RETURNED,
    /** 부분 취소: 결제 부분 환불 접수 (ADR 0024, 취소 건 id 를 싣는다) */
    PAYMENT_PARTIALLY_REFUNDED,
    /** 부분 취소: 포인트 부분 환불 (ADR 0024, 취소 건 id 를 싣는다) */
    POINT_PARTIALLY_REFUNDED,
    /** 부분 취소: 줄 단위 재고 반환 (ADR 0024, 취소 건 id 를 싣는다) */
    STOCK_LINES_RETURNED,
    /** 쿠폰 사용 (ADR 0028) */
    COUPON_USED,
    /** 쿠폰을 쓰지 않음 (주인·상태·만료·할인액·최소 주문금액이 맞지 않음, ADR 0028) */
    COUPON_USE_FAILED,
    /** 쿠폰 복원 (돌려줄 것이 없었던 경우 포함, ADR 0028) */
    COUPON_RESTORED
}
