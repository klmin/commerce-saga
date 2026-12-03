package com.klmin.commerce.couponservice.coupon.domain;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * 주문 하나의 쿠폰 사용 기록 애그리거트 (orderId 당 하나, ADR 0028).
 * <ul>
 *   <li>같은 주문의 UseCoupon 이 다시 오면 이 기록으로 처음 결과를 다시 응답하고 다시 쓰지 않는다</li>
 *   <li>RestoreCoupon(보상)은 USED 일 때만 쿠폰을 돌려준다. 기록이 없으면 RESTORED 를 남겨 늦게 온 UseCoupon 을 막는다</li>
 * </ul>
 */
public final class CouponUsage {

    public static final int REASON_MAX_LENGTH = 200;

    private final UUID orderId;
    private final UUID userCouponId;
    private final UserId userId;
    private final String reason;
    private final Instant createdAt;
    private CouponUsageStatus status;
    private Instant updatedAt;

    private CouponUsage(UUID orderId, UUID userCouponId, UserId userId, CouponUsageStatus status, String reason,
                        Instant createdAt, Instant updatedAt) {
        this.orderId = Objects.requireNonNull(orderId, "orderId");
        this.userCouponId = userCouponId;
        this.userId = userId;
        this.status = Objects.requireNonNull(status, "status");
        this.reason = reason == null || reason.length() <= REASON_MAX_LENGTH
                ? reason : reason.substring(0, REASON_MAX_LENGTH);
        this.createdAt = Objects.requireNonNull(createdAt, "createdAt");
        this.updatedAt = Objects.requireNonNull(updatedAt, "updatedAt");
    }

    public static CouponUsage used(UUID orderId, UUID userCouponId, UserId userId, Instant now) {
        return new CouponUsage(orderId, Objects.requireNonNull(userCouponId, "userCouponId"),
                Objects.requireNonNull(userId, "userId"), CouponUsageStatus.USED, null, now, now);
    }

    /** 거절 기록. 커맨드 값을 그대로 남긴다(없으면 null). 쿠폰 상태는 바꾸지 않았다 */
    public static CouponUsage rejected(UUID orderId, UUID userCouponId, UUID userId, String reason, Instant now) {
        return new CouponUsage(orderId, userCouponId, userId == null ? null : UserId.of(userId),
                CouponUsageStatus.REJECTED, reason, now, now);
    }

    /** 사용 기록 없이 RestoreCoupon 이 먼저 온 경우 */
    public static CouponUsage restoredWithoutUsage(UUID orderId, Instant now) {
        return new CouponUsage(orderId, null, null, CouponUsageStatus.RESTORED, "restored before usage", now, now);
    }

    public static CouponUsage restore(UUID orderId, UUID userCouponId, UserId userId, CouponUsageStatus status,
                                      String reason, Instant createdAt, Instant updatedAt) {
        return new CouponUsage(orderId, userCouponId, userId, status, reason, createdAt, updatedAt);
    }

    /** 보상. @return 실제로 쿠폰을 돌려줘야 하면 true (USED 에서만) */
    public boolean markRestored(Instant now) {
        if (status != CouponUsageStatus.USED) {
            return false;
        }
        status = CouponUsageStatus.RESTORED;
        updatedAt = now;
        return true;
    }

    public UUID orderId() {
        return orderId;
    }

    public UUID userCouponId() {
        return userCouponId;
    }

    public UserId userId() {
        return userId;
    }

    public CouponUsageStatus status() {
        return status;
    }

    public String reason() {
        return reason;
    }

    public Instant createdAt() {
        return createdAt;
    }

    public Instant updatedAt() {
        return updatedAt;
    }
}
