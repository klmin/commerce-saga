package com.klmin.commerce.couponservice.coupon.application.service;

import com.klmin.commerce.couponservice.common.error.InvariantViolationException;
import com.klmin.commerce.couponservice.coupon.application.port.in.UseCouponCommand;
import com.klmin.commerce.couponservice.coupon.application.port.out.CouponPort;
import com.klmin.commerce.couponservice.coupon.application.port.out.CouponUsagePort;
import com.klmin.commerce.couponservice.coupon.application.port.out.ProcessedMessagePort;
import com.klmin.commerce.couponservice.coupon.application.port.out.SendCouponReplyPort;
import com.klmin.commerce.couponservice.coupon.application.port.out.UserCouponPort;
import com.klmin.commerce.couponservice.coupon.domain.Coupon;
import com.klmin.commerce.couponservice.coupon.domain.CouponUsage;
import com.klmin.commerce.couponservice.coupon.domain.CouponUsageStatus;
import com.klmin.commerce.couponservice.coupon.domain.UserCoupon;
import com.klmin.commerce.couponservice.coupon.domain.UserCouponStatus;
import com.klmin.commerce.couponservice.coupon.domain.UserId;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** 쿠폰 사용·복원 (ADR 0028). port.out 은 인메모리 */
class CouponUseServiceTest {

    static final Instant NOW = Instant.parse("2026-12-03T00:00:00Z");
    static final UUID OWNER = UUID.randomUUID();

    final Coupon coupon = Coupon.create(UUID.randomUUID(), "3천원", 3_000, 10_000, 10, null,
            NOW.plus(Duration.ofDays(7)), NOW.plus(Duration.ofDays(30)), NOW);
    final UserCoupon userCoupon = UserCoupon.issue(UUID.randomUUID(), coupon.id(), UserId.of(OWNER), NOW);

    final Map<UUID, UserCoupon> userCoupons = new HashMap<>(Map.of(userCoupon.id(), userCoupon));
    final Map<UUID, CouponUsage> usages = new HashMap<>();
    final Set<UUID> processed = new HashSet<>();
    final List<String> replies = new ArrayList<>();

    final CouponUseService service = new CouponUseService(new CouponPort() {
        @Override
        public Optional<Coupon> findById(UUID couponId) {
            return couponId.equals(coupon.id()) ? Optional.of(coupon) : Optional.empty();
        }

        @Override
        public void insert(Coupon c) {
            throw new UnsupportedOperationException();
        }

        @Override
        public boolean increaseIssued(UUID couponId, Instant now) {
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
        public boolean markUsed(UUID id, UUID orderId, Instant now) {
            UserCoupon c = userCoupons.get(id);
            if (c == null || c.status() != UserCouponStatus.ISSUED) {
                return false;
            }
            userCoupons.put(id, UserCoupon.restore(id, c.couponId(), c.userId(), UserCouponStatus.USED, orderId,
                    c.issuedAt(), now));
            return true;
        }

        @Override
        public boolean markRestored(UUID id, UUID orderId) {
            UserCoupon c = userCoupons.get(id);
            if (c == null || c.status() != UserCouponStatus.USED || !orderId.equals(c.usedOrderId())) {
                return false;
            }
            userCoupons.put(id, UserCoupon.restore(id, c.couponId(), c.userId(), UserCouponStatus.ISSUED, null,
                    c.issuedAt(), null));
            return true;
        }
    }, new CouponUsagePort() {
        @Override
        public Optional<CouponUsage> findByOrderId(UUID orderId) {
            return Optional.ofNullable(usages.get(orderId));
        }

        @Override
        public void insert(CouponUsage usage) {
            assertThat(usages.putIfAbsent(usage.orderId(), usage)).as("주문당 기록 하나").isNull();
        }

        @Override
        public void update(CouponUsage usage) {
            usages.put(usage.orderId(), usage);
        }
    }, new SendCouponReplyPort() {
        @Override
        public void couponUsed(UUID orderId) {
            replies.add("used");
        }

        @Override
        public void couponUseFailed(UUID orderId, String reason) {
            replies.add("failed:" + reason);
        }

        @Override
        public void couponRestored(UUID orderId) {
            replies.add("restored");
        }
    }, (ProcessedMessagePort) processed::add, Clock.fixed(NOW, ZoneOffset.UTC));

    private UseCouponCommand use(UUID orderId, UUID user, long discount, long orderAmount) {
        return new UseCouponCommand(orderId, user, userCoupon.id(), discount, orderAmount);
    }

    private UserCouponStatus status() {
        return userCoupons.get(userCoupon.id()).status();
    }

    @Test
    void use_marksUsed_andReplies() {
        UUID order = UUID.randomUUID();

        service.use(UUID.randomUUID(), use(order, OWNER, 3_000, 12_000));

        assertThat(status()).isEqualTo(UserCouponStatus.USED);
        assertThat(userCoupons.get(userCoupon.id()).usedOrderId()).isEqualTo(order);
        assertThat(usages.get(order).status()).isEqualTo(CouponUsageStatus.USED);
        assertThat(replies).containsExactly("used");
    }

    @Test
    void sameMessageTwice_doesNothingSecondTime_sameOrderNewMessage_repliesFirstResult() {
        UUID order = UUID.randomUUID();
        UUID message = UUID.randomUUID();

        service.use(message, use(order, OWNER, 3_000, 12_000));
        service.use(message, use(order, OWNER, 3_000, 12_000));
        service.use(UUID.randomUUID(), use(order, OWNER, 3_000, 12_000));

        assertThat(replies).containsExactly("used", "used");
        assertThat(status()).isEqualTo(UserCouponStatus.USED);
    }

    @Test
    void secondOrderWithSameCoupon_isRejected_alreadyUsed() {
        service.use(UUID.randomUUID(), use(UUID.randomUUID(), OWNER, 3_000, 12_000));
        UUID second = UUID.randomUUID();

        service.use(UUID.randomUUID(), use(second, OWNER, 3_000, 12_000));

        assertThat(replies).containsExactly("used", "failed:ALREADY_USED");
        assertThat(usages.get(second).status()).isEqualTo(CouponUsageStatus.REJECTED);
    }

    @Test
    void rejections_doNotTouchCoupon() {
        service.use(UUID.randomUUID(), use(UUID.randomUUID(), UUID.randomUUID(), 3_000, 12_000));
        service.use(UUID.randomUUID(), use(UUID.randomUUID(), OWNER, 2_000, 12_000));
        service.use(UUID.randomUUID(), use(UUID.randomUUID(), OWNER, 3_000, 9_000));
        service.use(UUID.randomUUID(), new UseCouponCommand(UUID.randomUUID(), OWNER, UUID.randomUUID(), 3_000,
                12_000));
        service.use(UUID.randomUUID(), use(UUID.randomUUID(), OWNER, 0, 12_000));
        service.use(UUID.randomUUID(), new UseCouponCommand(UUID.randomUUID(), null, userCoupon.id(), 3_000,
                12_000));

        assertThat(replies).hasSize(6).satisfiesExactly(
                r -> assertThat(r).isEqualTo("failed:NOT_OWNER"),
                r -> assertThat(r).isEqualTo("failed:DISCOUNT_MISMATCH"),
                r -> assertThat(r).isEqualTo("failed:BELOW_MIN_ORDER_AMOUNT"),
                r -> assertThat(r).isEqualTo("failed:COUPON_NOT_FOUND"),
                r -> assertThat(r).startsWith("failed:invalid command"),
                r -> assertThat(r).startsWith("failed:invalid command"));
        assertThat(status()).isEqualTo(UserCouponStatus.ISSUED);
    }

    @Test
    void restore_returnsCoupon_onceAndAlwaysReplies() {
        UUID order = UUID.randomUUID();
        service.use(UUID.randomUUID(), use(order, OWNER, 3_000, 12_000));

        service.restore(UUID.randomUUID(), order);
        service.restore(UUID.randomUUID(), order);

        assertThat(status()).isEqualTo(UserCouponStatus.ISSUED);
        assertThat(usages.get(order).status()).isEqualTo(CouponUsageStatus.RESTORED);
        assertThat(replies).containsExactly("used", "restored", "restored");

        // 돌려받은 쿠폰은 다른 주문에 다시 쓸 수 있다
        service.use(UUID.randomUUID(), use(UUID.randomUUID(), OWNER, 3_000, 12_000));
        assertThat(replies).last().isEqualTo("used");
    }

    @Test
    void restoreBeforeUse_blocksLateUse() {
        UUID order = UUID.randomUUID();

        service.restore(UUID.randomUUID(), order);
        service.use(UUID.randomUUID(), use(order, OWNER, 3_000, 12_000));

        assertThat(replies).containsExactly("restored", "failed:coupon usage already restored");
        assertThat(status()).as("늦은 사용은 쿠폰을 쓰지 않는다").isEqualTo(UserCouponStatus.ISSUED);
    }

    @Test
    void restoreOfRejectedUse_leavesCouponAlone() {
        UUID first = UUID.randomUUID();
        service.use(UUID.randomUUID(), use(first, OWNER, 3_000, 12_000));
        UUID rejected = UUID.randomUUID();
        service.use(UUID.randomUUID(), use(rejected, OWNER, 3_000, 12_000));

        service.restore(UUID.randomUUID(), rejected);

        assertThat(status()).as("다른 주문이 쓴 쿠폰은 그대로").isEqualTo(UserCouponStatus.USED);
        assertThat(replies).last().isEqualTo("restored");
    }

    @Test
    void restore_whenCouponNotHeldByOrder_isInvariantViolation() {
        UUID order = UUID.randomUUID();
        usages.put(order, CouponUsage.used(order, userCoupon.id(), UserId.of(OWNER), NOW));

        assertThatThrownBy(() -> service.restore(UUID.randomUUID(), order))
                .isInstanceOf(InvariantViolationException.class);
    }
}
