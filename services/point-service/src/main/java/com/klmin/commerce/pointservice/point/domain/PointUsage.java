package com.klmin.commerce.pointservice.point.domain;

import com.klmin.commerce.pointservice.common.error.DomainValidationException;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * 주문 하나의 포인트 사용 기록 애그리거트 (orderId 당 하나).
 * <ul>
 *   <li>같은 주문의 UsePoint 가 다시 오면 이 기록으로 응답하고 다시 차감하지 않는다</li>
 *   <li>RefundPoint(보상)는 USED 일 때만 이 기록의 금액만큼 돌려준다</li>
 * </ul>
 * 전이: USED -> REFUNDED. REJECTED, REFUNDED 는 끝 상태.
 */
public final class PointUsage {

    public static final int REASON_MAX_LENGTH = 200;

    private final UUID orderId;
    private final UserId userId;
    private final Points amount;
    private final String reason;
    private final Instant createdAt;
    private PointUsageStatus status;
    private Instant updatedAt;

    private PointUsage(UUID orderId, UserId userId, Points amount, PointUsageStatus status, String reason,
                       Instant createdAt, Instant updatedAt) {
        this.orderId = Objects.requireNonNull(orderId, "orderId");
        this.userId = userId;
        this.amount = Objects.requireNonNull(amount, "amount");
        this.status = Objects.requireNonNull(status, "status");
        this.reason = truncate(reason);
        this.createdAt = Objects.requireNonNull(createdAt, "createdAt");
        this.updatedAt = Objects.requireNonNull(updatedAt, "updatedAt");
    }

    public static PointUsage used(UUID orderId, UserId userId, Points amount, Instant now) {
        Objects.requireNonNull(userId, "userId");
        if (!amount.isPositive()) {
            throw new IllegalArgumentException("used amount must be positive: " + amount.value());
        }
        return new PointUsage(orderId, userId, amount, PointUsageStatus.USED, null, now, now);
    }

    /**
     * 거절 기록. 커맨드 값을 그대로 받되, 잘못된 값(음수 금액)은 남기지 않는다(0). userId 가 없으면 사용자 없음.
     * 거절 기록은 차감·환불에 쓰이지 않고 사유(reason)로 남는다.
     */
    public static PointUsage rejected(UUID orderId, UUID userId, long amount, String reason, Instant now) {
        return new PointUsage(orderId, userId != null ? UserId.of(userId) : null, Points.of(Math.max(amount, 0L)),
                PointUsageStatus.REJECTED, reason, now, now);
    }

    /** 사용 기록 없이 RefundPoint 가 먼저 온 경우. 늦게 온 UsePoint 가 차감하지 못하게 막는다 */
    public static PointUsage refundedWithoutUsage(UUID orderId, Instant now) {
        return new PointUsage(orderId, null, Points.ZERO, PointUsageStatus.REFUNDED, "refunded before usage", now, now);
    }

    public static PointUsage restore(UUID orderId, UserId userId, Points amount, PointUsageStatus status, String reason,
                                     Instant createdAt, Instant updatedAt) {
        return new PointUsage(orderId, userId, amount, status, reason, createdAt, updatedAt);
    }

    /** 보상. @return 실제로 돌려줘야 하면 true (USED 에서만) */
    public boolean refund(Instant now) {
        if (status != PointUsageStatus.USED) {
            return false;
        }
        status = PointUsageStatus.REFUNDED;
        updatedAt = now;
        return true;
    }

    /**
     * 완료된 주문의 부분 환불을 받을 수 있는지 검사한다 (ADR 0024). 차감한(USED) 기록이어야 하고, 앞선 부분 환불 합 +
     * 이번 포인트가 사용한 포인트를 넘으면 안 된다. 통째 환불(REFUNDED)된 기록은 받지 않는다.
     *
     * @param alreadyRefunded 이 주문의 앞선 부분 환불 합 (계정 행을 잠근 트랜잭션에서 구한 값)
     * @throws DomainValidationException 받을 수 없음
     */
    public void checkPartialRefund(Points alreadyRefunded, Points refund) {
        Objects.requireNonNull(alreadyRefunded, "alreadyRefunded");
        if (!Objects.requireNonNull(refund, "refund").isPositive()) {
            throw new DomainValidationException("refund points must be positive");
        }
        if (status != PointUsageStatus.USED) {
            throw new DomainValidationException("partial refund needs a used point usage: status=" + status);
        }
        // 더하지 않고 남은 포인트와 비교한다(넘침 없음). 둘 다 0 이상이라 뺄셈은 넘치지 않는다
        if (refund.value() > amount.value() - alreadyRefunded.value()) {
            throw new DomainValidationException("refund exceeds used points: used=" + amount.value()
                    + ", alreadyRefunded=" + alreadyRefunded.value() + ", refund=" + refund.value());
        }
    }

    private static String truncate(String reason) {
        if (reason == null || reason.isBlank()) {
            return null;
        }
        String trimmed = reason.strip();
        return trimmed.length() > REASON_MAX_LENGTH ? trimmed.substring(0, REASON_MAX_LENGTH) : trimmed;
    }

    public UUID orderId() {
        return orderId;
    }

    /** 사용 전 환불 기록·잘못된 커맨드의 거절 기록이면 null */
    public UserId userId() {
        return userId;
    }

    public Points amount() {
        return amount;
    }

    public PointUsageStatus status() {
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
