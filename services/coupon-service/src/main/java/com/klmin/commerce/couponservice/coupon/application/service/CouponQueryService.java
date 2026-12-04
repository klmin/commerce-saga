package com.klmin.commerce.couponservice.coupon.application.service;

import com.klmin.commerce.couponservice.coupon.application.port.in.ClaimableCouponResult;
import com.klmin.commerce.couponservice.coupon.application.port.in.CouponQueryUseCase;
import com.klmin.commerce.couponservice.coupon.application.port.in.MyCouponResult;
import com.klmin.commerce.couponservice.coupon.application.port.out.CouponQueryPort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.util.List;
import java.util.UUID;

@Service
class CouponQueryService implements CouponQueryUseCase {

    private final CouponQueryPort queryPort;
    private final Clock clock;

    CouponQueryService(CouponQueryPort queryPort, Clock clock) {
        this.queryPort = queryPort;
        this.clock = clock;
    }

    @Override
    @Transactional(readOnly = true)
    public List<ClaimableCouponResult> claimable(UUID userId) {
        return queryPort.findClaimable(userId, clock.instant());
    }

    @Override
    @Transactional(readOnly = true)
    public List<MyCouponResult> mine(UUID userId) {
        return queryPort.findMine(userId);
    }
}
