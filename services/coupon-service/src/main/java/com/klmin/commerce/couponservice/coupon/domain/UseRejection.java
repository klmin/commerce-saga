package com.klmin.commerce.couponservice.coupon.domain;

/** 쿠폰을 주문에 쓸 수 없는 이유 (CouponUseFailed 의 reason, 주문 취소 사유로 화면에 나간다, ADR 0028) */
public enum UseRejection {
    /** 받은 쿠폰 id 가 없다 */
    COUPON_NOT_FOUND,
    /** 다른 사용자의 쿠폰 (남의 쿠폰 id 로 주문) */
    NOT_OWNER,
    /** 이미 다른 주문에 썼다 */
    ALREADY_USED,
    /** 사용 만료가 지났다 */
    EXPIRED,
    /** 주문에 실린 할인액이 쿠폰 할인액과 다르다 (화면이 오래된 값) */
    DISCOUNT_MISMATCH,
    /** 주문 총액이 최소 주문금액보다 작다 */
    BELOW_MIN_ORDER_AMOUNT
}
