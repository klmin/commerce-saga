package com.klmin.commerce.contract.coupon;

import java.util.UUID;

/**
 * 응답(coupon -> order): 쿠폰을 쓰지 않았다. reason 은 NOT_OWNER, ALREADY_USED, EXPIRED, DISCOUNT_MISMATCH,
 * BELOW_MIN_ORDER_AMOUNT, COUPON_NOT_FOUND 등 (ADR 0028)
 */
public record CouponUseFailed(UUID orderId, String reason) {

    public static final String TYPE = "CouponUseFailed";
}
