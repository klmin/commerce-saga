package com.klmin.commerce.contract.coupon;

import java.util.UUID;

/** 응답(coupon -> order): 쿠폰을 이 주문에 썼다 */
public record CouponUsed(UUID orderId) {

    public static final String TYPE = "CouponUsed";
}
