package com.klmin.commerce.couponservice.coupon.application.service;

import com.github.f4b6a3.uuid.UuidCreator;
import com.klmin.commerce.couponservice.coupon.application.port.in.AdminCouponResult;
import com.klmin.commerce.couponservice.coupon.application.port.in.CreateCouponCommand;
import com.klmin.commerce.couponservice.coupon.application.port.in.ManageCouponsUseCase;
import com.klmin.commerce.couponservice.coupon.application.port.out.CouponPort;
import com.klmin.commerce.couponservice.coupon.application.port.out.CouponQueryPort;
import com.klmin.commerce.couponservice.coupon.domain.Coupon;
import java.time.Clock;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class ManageCouponsService implements ManageCouponsUseCase {

    private final CouponPort couponPort;
    private final CouponQueryPort queryPort;
    private final Clock clock;

    ManageCouponsService(CouponPort couponPort, CouponQueryPort queryPort, Clock clock) {
        this.couponPort = couponPort;
        this.queryPort = queryPort;
        this.clock = clock;
    }

    @Override
    @Transactional
    public AdminCouponResult create(CreateCouponCommand command) {
        Coupon coupon = Coupon.create(
                UuidCreator.getTimeOrderedEpoch(),
                command.name(),
                command.discountAmount(),
                command.minOrderAmount(),
                command.totalQuantity(),
                command.issueStartsAt(),
                command.issueEndsAt(),
                command.expiresAt(),
                clock.instant());
        couponPort.insert(coupon);
        return new AdminCouponResult(
                coupon.id(),
                coupon.name(),
                coupon.discountAmount().value(),
                coupon.minOrderAmount().value(),
                coupon.totalQuantity(),
                0,
                0,
                coupon.issueStartsAt(),
                coupon.issueEndsAt(),
                coupon.expiresAt(),
                coupon.createdAt(),
                coupon.issueMethod());
    }

    @Override
    @Transactional(readOnly = true)
    public List<AdminCouponResult> list() {
        return queryPort.findAllForAdmin();
    }
}
