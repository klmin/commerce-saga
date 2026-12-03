package com.klmin.commerce.contract.coupon;

import java.util.UUID;

/**
 * 보상 커맨드(order -> coupon): 이 주문에 쓴 쿠폰을 돌려줘라. 쓴 적이 없어도(사용 전에 도착) 안전하고 항상
 * {@link CouponRestored} 로 응답한다. 그 뒤 늦게 온 같은 주문의 {@link UseCoupon} 은 실패로 응답한다 (ADR 0028)
 */
public record RestoreCoupon(UUID orderId) {

    public static final String TYPE = "RestoreCoupon";
}
