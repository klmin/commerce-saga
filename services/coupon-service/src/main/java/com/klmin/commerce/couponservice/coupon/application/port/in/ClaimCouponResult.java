package com.klmin.commerce.couponservice.coupon.application.port.in;

/** 쿠폰 받기 결과. created = 이번에 처음 받았는지 (아니면 이미 받은 쿠폰을 돌려준 것) */
public record ClaimCouponResult(boolean created, MyCouponResult coupon) {
}
