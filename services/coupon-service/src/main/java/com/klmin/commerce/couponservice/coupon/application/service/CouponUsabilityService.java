package com.klmin.commerce.couponservice.coupon.application.service;

import com.klmin.commerce.couponservice.common.error.DomainValidationException;
import com.klmin.commerce.couponservice.common.error.InvariantViolationException;
import com.klmin.commerce.couponservice.coupon.application.port.in.CheckCouponUsabilityUseCase;
import com.klmin.commerce.couponservice.coupon.application.port.in.CouponUsabilityResult;
import com.klmin.commerce.couponservice.coupon.application.port.out.CouponPort;
import com.klmin.commerce.couponservice.coupon.application.port.out.UserCouponPort;
import com.klmin.commerce.couponservice.coupon.domain.Coupon;
import com.klmin.commerce.couponservice.coupon.domain.Money;
import com.klmin.commerce.couponservice.coupon.domain.UseRejection;
import com.klmin.commerce.couponservice.coupon.domain.UserCoupon;
import com.klmin.commerce.couponservice.coupon.domain.UserId;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.util.Optional;
import java.util.UUID;

/** 주문 전 쿠폰 확인 (ADR 0030). 쿠폰 단계와 같은 {@link UserCoupon#checkUsable} 로 판단하고 아무것도 바꾸지 않는다 */
@Service
class CouponUsabilityService implements CheckCouponUsabilityUseCase {

    private final CouponPort couponPort;
    private final UserCouponPort userCouponPort;
    private final Clock clock;

    CouponUsabilityService(CouponPort couponPort, UserCouponPort userCouponPort, Clock clock) {
        this.couponPort = couponPort;
        this.userCouponPort = userCouponPort;
        this.clock = clock;
    }

    @Override
    @Transactional(readOnly = true)
    public CouponUsabilityResult check(UUID userId, UUID userCouponId, long discountAmount, long orderAmount) {
        if (discountAmount <= 0 || orderAmount < 0) {
            throw new DomainValidationException("discountAmount must be positive and orderAmount not negative");
        }
        UserId user = UserId.of(userId);
        Optional<UserCoupon> found = userCouponPort.findById(userCouponId);
        // 남의 쿠폰 id 는 없는 것과 같게 답한다 (IDOR: 남의 쿠폰이 있는지·상태를 알려 주지 않는다)
        if (found.isEmpty() || !found.get().userId().equals(user)) {
            return CouponUsabilityResult.rejected(UseRejection.COUPON_NOT_FOUND.name());
        }
        UserCoupon userCoupon = found.get();
        Coupon coupon = couponPort.findById(userCoupon.couponId())
                .orElseThrow(() -> new InvariantViolationException("coupon definition disappeared: couponId="
                        + userCoupon.couponId()));
        return userCoupon.checkUsable(coupon, user, Money.of(discountAmount), Money.of(orderAmount), clock.instant())
                .map(r -> CouponUsabilityResult.rejected(r.name()))
                .orElseGet(CouponUsabilityResult::ok);
    }
}
