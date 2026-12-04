package com.klmin.commerce.couponservice.coupon.domain;

/** 주문별 쿠폰 사용 기록의 상태. USED -> RESTORED. REJECTED, RESTORED 는 끝 상태 */
public enum CouponUsageStatus {
    USED,
    REJECTED,
    RESTORED
}
