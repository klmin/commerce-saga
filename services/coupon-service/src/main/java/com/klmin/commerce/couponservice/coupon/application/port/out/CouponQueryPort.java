package com.klmin.commerce.couponservice.coupon.application.port.out;

import com.klmin.commerce.couponservice.coupon.application.port.in.AdminCouponResult;
import com.klmin.commerce.couponservice.coupon.application.port.in.ClaimableCouponResult;
import com.klmin.commerce.couponservice.coupon.application.port.in.MyCouponResult;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** 쿠폰 조회 (DTO 직접 조회, 애그리거트를 거치지 않는다) */
public interface CouponQueryPort {

    /** now 에 발급 기간 안인 쿠폰과 이 사용자가 받았는지 (발급 끝이 가까운 순, 최대 100개) */
    List<ClaimableCouponResult> findClaimable(UUID userId, Instant now);

    /** 이 사용자가 받은 쿠폰 (최근에 받은 순, 최대 100개) */
    List<MyCouponResult> findMine(UUID userId);

    /** 이 사용자가 이 쿠폰 정의로 받은 쿠폰 */
    Optional<MyCouponResult> findMine(UUID userId, UUID couponId);

    /** registeredAt 에 가입한 회원에게 줄 신규가입 쿠폰 (id 순) */
    List<UUID> findSignupCouponIds(Instant registeredAt);

    /** 모든 쿠폰 (최근에 만든 순, 최대 200개) */
    List<AdminCouponResult> findAllForAdmin();
}
