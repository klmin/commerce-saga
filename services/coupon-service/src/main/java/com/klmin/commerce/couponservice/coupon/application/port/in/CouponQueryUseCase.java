package com.klmin.commerce.couponservice.coupon.application.port.in;

import java.util.List;
import java.util.UUID;

/** 사용자 쿠폰 조회. 사용자는 토큰 sub 로만 거른다 */
public interface CouponQueryUseCase {

    /** 지금 발급 기간 안인 쿠폰과 내가 받았는지 (발급 끝이 가까운 순) */
    List<ClaimableCouponResult> claimable(UUID userId);

    /** 내가 받은 쿠폰 (최근에 받은 순) */
    List<MyCouponResult> mine(UUID userId);
}
