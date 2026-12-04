package com.klmin.commerce.contract.coupon;

import java.util.UUID;

/** 응답(coupon -> order): 이 주문의 쿠폰을 돌려줬다(돌려줄 것이 없었던 경우 포함) */
public record CouponRestored(UUID orderId) {

    public static final String TYPE = "CouponRestored";
}
