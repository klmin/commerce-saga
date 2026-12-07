package com.klmin.commerce.couponservice.coupon.application.port.in;

/**
 * @param usable 지금 이 주문에 쓸 수 있다
 * @param reason 쓸 수 없는 이유 (UseRejection 이름, 쓸 수 있으면 null). 남의 쿠폰도 COUPON_NOT_FOUND
 */
public record CouponUsabilityResult(boolean usable, String reason) {

    public static CouponUsabilityResult ok() {
        return new CouponUsabilityResult(true, null);
    }

    public static CouponUsabilityResult rejected(String reason) {
        return new CouponUsabilityResult(false, reason);
    }
}
