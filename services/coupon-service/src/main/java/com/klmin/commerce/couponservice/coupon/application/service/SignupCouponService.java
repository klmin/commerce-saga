package com.klmin.commerce.couponservice.coupon.application.service;

import com.github.f4b6a3.uuid.UuidCreator;
import com.klmin.commerce.couponservice.coupon.application.port.in.IssueSignupCouponsUseCase;
import com.klmin.commerce.couponservice.coupon.application.port.out.CouponPort;
import com.klmin.commerce.couponservice.coupon.application.port.out.CouponQueryPort;
import com.klmin.commerce.couponservice.coupon.application.port.out.ProcessedMessagePort;
import com.klmin.commerce.couponservice.coupon.application.port.out.UserCouponPort;
import com.klmin.commerce.couponservice.coupon.domain.UserCoupon;
import com.klmin.commerce.couponservice.coupon.domain.UserId;
import java.time.Clock;
import java.time.Instant;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 가입 → 신규가입 쿠폰 (auth.events 코레오그래피, ADR 0057).
 * 멱등 두 겹: 같은 메시지의 재전달은 processed_message, 내용이 같은 다른 메시지는 이미 받은 쿠폰이 거른다.
 * 기간은 처리하는 지금이 아니라 가입 시각으로 본다. 이 서비스가 멈춰 있다가 늦게 처리해도 결과가 같다
 */
@Service
class SignupCouponService implements IssueSignupCouponsUseCase {

    private static final Logger log = LoggerFactory.getLogger(SignupCouponService.class);

    private final CouponPort couponPort;
    private final UserCouponPort userCouponPort;
    private final CouponQueryPort queryPort;
    private final ProcessedMessagePort processedMessagePort;
    private final Clock clock;

    SignupCouponService(
            CouponPort couponPort,
            UserCouponPort userCouponPort,
            CouponQueryPort queryPort,
            ProcessedMessagePort processedMessagePort,
            Clock clock) {
        this.couponPort = couponPort;
        this.userCouponPort = userCouponPort;
        this.queryPort = queryPort;
        this.processedMessagePort = processedMessagePort;
        this.clock = clock;
    }

    @Override
    @Transactional
    public void issue(UUID messageId, UUID userId, Instant registeredAt) {
        if (!processedMessagePort.markProcessed(messageId)) {
            log.info("이미 처리한 메시지 건너뜀: UserRegistered (messageId={}, userId={})", messageId, userId);
            return;
        }
        for (UUID couponId : queryPort.findSignupCouponIds(registeredAt)) {
            issueOne(couponId, userId, registeredAt);
        }
    }

    private void issueOne(UUID couponId, UUID userId, Instant registeredAt) {
        if (queryPort.findMine(userId, couponId).isPresent()) {
            return;
        }
        if (!couponPort.increaseIssued(couponId, registeredAt)) {
            log.warn("신규가입 쿠폰 소진 (couponId={}, userId={})", couponId, userId);
            return;
        }
        UserCoupon issued =
                UserCoupon.issue(UuidCreator.getTimeOrderedEpoch(), couponId, UserId.of(userId), clock.instant());
        if (!userCouponPort.insertIfAbsent(issued)) {
            // 같은 회원의 다른 메시지가 그사이에 먼저 넣었다. 롤백해 발급 수를 되돌리고, 다시 처리할 때 받은 쿠폰으로 거른다
            throw new IllegalStateException("signup coupon issued concurrently: " + couponId);
        }
        log.info("신규가입 쿠폰 발급 (couponId={}, userId={})", couponId, userId);
    }
}
