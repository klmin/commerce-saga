package com.klmin.commerce.couponservice.coupon.application.port.in;

import java.util.UUID;

/** 선착순 쿠폰 받기 (ADR 0028 결정 3) */
public interface ClaimCouponUseCase {

    /**
     * 이미 받았으면 수량·기간과 상관없이 그 쿠폰을 돌려준다(멱등). 아니면 수량·기간 조건부로 한 장 받는다
     *
     * @throws com.klmin.commerce.couponservice.coupon.application.CouponNotFoundException 없는 쿠폰 (404)
     * @throws com.klmin.commerce.couponservice.coupon.application.CouponNotClaimableException 소진·기간 아님 (409)
     */
    ClaimCouponResult claim(UUID userId, UUID couponId);
}
