package com.klmin.commerce.couponservice.coupon.domain;

/** 받은 쿠폰의 상태. 복원(보상)하면 USED 에서 ISSUED 로 돌아간다 */
public enum UserCouponStatus {
    ISSUED,
    USED
}
