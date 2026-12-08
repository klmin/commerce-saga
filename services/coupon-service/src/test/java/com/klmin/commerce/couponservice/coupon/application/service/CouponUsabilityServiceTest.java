package com.klmin.commerce.couponservice.coupon.application.service;

import com.klmin.commerce.couponservice.common.error.DomainValidationException;
import com.klmin.commerce.couponservice.coupon.application.port.in.CouponUsabilityResult;
import com.klmin.commerce.couponservice.coupon.application.port.out.CouponPort;
import com.klmin.commerce.couponservice.coupon.application.port.out.UserCouponPort;
import com.klmin.commerce.couponservice.coupon.domain.Coupon;
import com.klmin.commerce.couponservice.coupon.domain.UserCoupon;
import com.klmin.commerce.couponservice.coupon.domain.UserCouponStatus;
import com.klmin.commerce.couponservice.coupon.domain.UserId;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** 주문 전 쿠폰 확인 (ADR 0030): 쿠폰 단계와 같은 규칙, 남의 쿠폰은 없는 쿠폰과 같게 */
class CouponUsabilityServiceTest {

    static final Instant NOW = Instant.parse("2026-12-07T00:00:00Z");
    static final UUID OWNER = UUID.randomUUID();
    static final UUID OTHER = UUID.randomUUID();

    final Coupon coupon = Coupon.create(UUID.randomUUID(), "3천원", 3_000, 10_000, 10, null,
            NOW.plus(Duration.ofDays(7)), NOW.plus(Duration.ofDays(30)), NOW);
    final UserCoupon issued = UserCoupon.issue(UUID.randomUUID(), coupon.id(), UserId.of(OWNER), NOW);
    final Map<UUID, UserCoupon> userCoupons = new HashMap<>(Map.of(issued.id(), issued));

    private CouponUsabilityService service(Instant now) {
        return new CouponUsabilityService(new CouponPort() {
            @Override
            public Optional<Coupon> findById(UUID couponId) {
                return couponId.equals(coupon.id()) ? Optional.of(coupon) : Optional.empty();
            }

            @Override
            public void insert(Coupon c) {
                throw new UnsupportedOperationException();
            }

            @Override
            public boolean increaseIssued(UUID couponId, Instant at) {
                throw new UnsupportedOperationException();
            }
        }, new UserCouponPort() {
            @Override
            public Optional<UserCoupon> findById(UUID id) {
                return Optional.ofNullable(userCoupons.get(id));
            }

            @Override
            public boolean insertIfAbsent(UserCoupon c) {
                throw new UnsupportedOperationException();
            }

            @Override
            public boolean markUsed(UUID id, UUID orderId, Instant at) {
                throw new UnsupportedOperationException("확인은 상태를 바꾸지 않는다");
            }

            @Override
            public boolean markRestored(UUID id, UUID orderId) {
                throw new UnsupportedOperationException("확인은 상태를 바꾸지 않는다");
            }
        }, Clock.fixed(now, ZoneOffset.UTC));
    }

    @Test
    void usable() {
        assertThat(service(NOW).check(OWNER, issued.id(), 3_000, 10_000)).isEqualTo(CouponUsabilityResult.ok());
        assertThat(userCoupons.get(issued.id()).status()).isEqualTo(UserCouponStatus.ISSUED);
    }

    @Test
    void sameReasonsAsCouponStep() {
        assertThat(service(NOW).check(OWNER, issued.id(), 2_500, 10_000).reason()).isEqualTo("DISCOUNT_MISMATCH");
        assertThat(service(NOW).check(OWNER, issued.id(), 3_000, 9_999).reason()).isEqualTo("BELOW_MIN_ORDER_AMOUNT");
        assertThat(service(NOW.plus(Duration.ofDays(31))).check(OWNER, issued.id(), 3_000, 10_000).reason())
                .isEqualTo("EXPIRED");

        userCoupons.put(issued.id(), UserCoupon.restore(issued.id(), coupon.id(), UserId.of(OWNER),
                UserCouponStatus.USED, UUID.randomUUID(), NOW, NOW));
        assertThat(service(NOW).check(OWNER, issued.id(), 3_000, 10_000))
                .isEqualTo(CouponUsabilityResult.rejected("ALREADY_USED"));
    }

    @Test
    void othersCouponLooksMissing() {
        assertThat(service(NOW).check(OTHER, issued.id(), 3_000, 10_000).reason()).isEqualTo("COUPON_NOT_FOUND");
        assertThat(service(NOW).check(OWNER, UUID.randomUUID(), 3_000, 10_000).reason())
                .isEqualTo("COUPON_NOT_FOUND");
    }

    @Test
    void invalidAmounts400() {
        assertThatThrownBy(() -> service(NOW).check(OWNER, issued.id(), 0, 10_000))
                .isInstanceOf(DomainValidationException.class);
        assertThatThrownBy(() -> service(NOW).check(OWNER, issued.id(), 3_000, -1))
                .isInstanceOf(DomainValidationException.class);
    }
}
