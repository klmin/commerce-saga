package com.klmin.commerce.couponservice.coupon.domain;

import java.time.Instant;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * 사용자가 받은 쿠폰 애그리거트 (ADR 0028). 쿠폰 정의는 id 로만 참조한다.
 * <p>
 * 사용·복원은 DB 의 조건부 UPDATE(상태가 ISSUED 일 때만 사용, 그 주문이 쓴 쿠폰만 복원)로 바꾼다. 같은 쿠폰을 두 주문이
 * 동시에 써도 하나만 바뀐다. 이 객체는 쓰기 전 검사({@link #checkUsable})를 맡는다
 */
public final class UserCoupon {

    private final UUID id;
    private final UUID couponId;
    private final UserId userId;
    private final UserCouponStatus status;
    private final UUID usedOrderId;
    private final Instant issuedAt;
    private final Instant usedAt;

    private UserCoupon(UUID id, UUID couponId, UserId userId, UserCouponStatus status, UUID usedOrderId,
                       Instant issuedAt, Instant usedAt) {
        this.id = Objects.requireNonNull(id, "id");
        this.couponId = Objects.requireNonNull(couponId, "couponId");
        this.userId = Objects.requireNonNull(userId, "userId");
        this.status = Objects.requireNonNull(status, "status");
        this.usedOrderId = usedOrderId;
        this.issuedAt = Objects.requireNonNull(issuedAt, "issuedAt");
        this.usedAt = usedAt;
    }

    public static UserCoupon issue(UUID id, UUID couponId, UserId userId, Instant now) {
        return new UserCoupon(id, couponId, userId, UserCouponStatus.ISSUED, null, now, null);
    }

    public static UserCoupon restore(UUID id, UUID couponId, UserId userId, UserCouponStatus status,
                                     UUID usedOrderId, Instant issuedAt, Instant usedAt) {
        return new UserCoupon(id, couponId, userId, status, usedOrderId, issuedAt, usedAt);
    }

    /**
     * 이 쿠폰을 주문에 쓸 수 있는지. 검사 순서: 주인 → 사용 여부 → 만료 → 할인액 → 최소 주문금액
     *
     * @param coupon      이 쿠폰의 정의
     * @param discount    주문에 실린 할인액(화면 계산)
     * @param orderAmount 주문 총액
     * @return 쓸 수 없으면 그 이유
     */
    public Optional<UseRejection> checkUsable(Coupon coupon, UserId user, Money discount, Money orderAmount,
                                              Instant now) {
        if (!coupon.id().equals(couponId)) {
            throw new IllegalArgumentException("coupon definition mismatch: " + coupon.id() + " != " + couponId);
        }
        if (!userId.equals(user)) {
            return Optional.of(UseRejection.NOT_OWNER);
        }
        if (status != UserCouponStatus.ISSUED) {
            return Optional.of(UseRejection.ALREADY_USED);
        }
        if (coupon.isExpired(now)) {
            return Optional.of(UseRejection.EXPIRED);
        }
        if (!coupon.discountAmount().equals(discount)) {
            return Optional.of(UseRejection.DISCOUNT_MISMATCH);
        }
        if (orderAmount.isLessThan(coupon.minOrderAmount())) {
            return Optional.of(UseRejection.BELOW_MIN_ORDER_AMOUNT);
        }
        return Optional.empty();
    }

    public UUID id() {
        return id;
    }

    public UUID couponId() {
        return couponId;
    }

    public UserId userId() {
        return userId;
    }

    public UserCouponStatus status() {
        return status;
    }

    public UUID usedOrderId() {
        return usedOrderId;
    }

    public Instant issuedAt() {
        return issuedAt;
    }

    public Instant usedAt() {
        return usedAt;
    }
}
