package com.klmin.commerce.couponservice.coupon.domain;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class UserCouponTest {

    static final Instant NOW = Instant.parse("2026-12-03T00:00:00Z");
    static final UserId OWNER = UserId.of(UUID.randomUUID());

    // 3,000원 할인, 최소 주문 10,000원, 30일 뒤 만료
    final Coupon coupon = Coupon.create(UUID.randomUUID(), "3천원", 3_000, 10_000, 10, null,
            NOW.plus(Duration.ofDays(7)), NOW.plus(Duration.ofDays(30)), NOW);
    final UserCoupon issued = UserCoupon.issue(UUID.randomUUID(), coupon.id(), OWNER, NOW);

    @Test
    void usable_whenAllChecksPass() {
        assertThat(issued.checkUsable(coupon, OWNER, Money.of(3_000), Money.of(10_000), NOW)).isEmpty();
    }

    @Test
    void checks_inOrder_owner_used_expired_discount_minOrder() {
        UserId other = UserId.of(UUID.randomUUID());
        UserCoupon used = UserCoupon.restore(issued.id(), coupon.id(), OWNER, UserCouponStatus.USED,
                UUID.randomUUID(), NOW, NOW);

        assertThat(used.checkUsable(coupon, other, Money.of(1), Money.of(0), NOW))
                .as("남의 쿠폰이면 다른 정보는 보지 않는다").contains(UseRejection.NOT_OWNER);
        assertThat(used.checkUsable(coupon, OWNER, Money.of(3_000), Money.of(10_000), NOW))
                .contains(UseRejection.ALREADY_USED);
        assertThat(issued.checkUsable(coupon, OWNER, Money.of(3_000), Money.of(10_000), coupon.expiresAt()))
                .contains(UseRejection.EXPIRED);
        assertThat(issued.checkUsable(coupon, OWNER, Money.of(2_000), Money.of(10_000), NOW))
                .contains(UseRejection.DISCOUNT_MISMATCH);
        assertThat(issued.checkUsable(coupon, OWNER, Money.of(3_000), Money.of(9_999), NOW))
                .contains(UseRejection.BELOW_MIN_ORDER_AMOUNT);
    }

    @Test
    void usage_restoresOnlyWhenUsed() {
        CouponUsage usage = CouponUsage.used(UUID.randomUUID(), issued.id(), OWNER, NOW);

        assertThat(usage.markRestored(NOW)).isTrue();
        assertThat(usage.status()).isEqualTo(CouponUsageStatus.RESTORED);
        assertThat(usage.markRestored(NOW)).as("두 번째 복원은 할 일이 없다").isFalse();
        assertThat(CouponUsage.rejected(UUID.randomUUID(), null, null, "x", NOW).markRestored(NOW)).isFalse();
        assertThat(CouponUsage.restoredWithoutUsage(UUID.randomUUID(), NOW).markRestored(NOW)).isFalse();
    }
}
