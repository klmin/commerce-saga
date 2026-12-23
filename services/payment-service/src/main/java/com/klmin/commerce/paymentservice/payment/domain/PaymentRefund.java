package com.klmin.commerce.paymentservice.payment.domain;

import com.klmin.commerce.paymentservice.common.error.DomainValidationException;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * 완료된 주문의 부분 취소 하나에 대한 부분 환불 (애그리거트, ADR 0024). 결제({@link Payment})는 id 로만 참조한다.
 * 주문의 취소 건(cancellationId)마다 하나라 같은 취소 건을 두 번 환불하지 않는다.
 * <pre>
 * 요청 기록(바로 응답) -> REQUESTED --(PG 부분 환불)--> REFUNDED
 * </pre>
 * 환불 한도(결제 금액 - 앞선 부분 환불 합)는 결제 행을 잠그고 {@link Payment#checkPartialRefund} 로 검사한다.
 */
public final class PaymentRefund {

    private final UUID id;
    private final UUID paymentId;
    private final UUID orderId;
    private final UUID cancellationId;
    private final Money amount;
    private final Instant createdAt;
    private PaymentRefundStatus status;
    private String reason;
    private int retries;
    private Instant updatedAt;

    private PaymentRefund(UUID id, UUID paymentId, UUID orderId, UUID cancellationId, Money amount,
                          PaymentRefundStatus status, String reason, int retries, Instant createdAt,
                          Instant updatedAt) {
        this.id = Objects.requireNonNull(id, "id");
        this.paymentId = Objects.requireNonNull(paymentId, "paymentId");
        this.orderId = Objects.requireNonNull(orderId, "orderId");
        this.cancellationId = Objects.requireNonNull(cancellationId, "cancellationId");
        if (!Objects.requireNonNull(amount, "amount").isPositive()) {
            throw new DomainValidationException("refund amount must be positive");
        }
        this.amount = amount;
        this.status = Objects.requireNonNull(status, "status");
        this.reason = reason;
        this.retries = retries;
        this.createdAt = Objects.requireNonNull(createdAt, "createdAt");
        this.updatedAt = Objects.requireNonNull(updatedAt, "updatedAt");
    }

    public static PaymentRefund requested(UUID id, UUID paymentId, UUID orderId, UUID cancellationId, Money amount,
                                          Instant now) {
        return new PaymentRefund(id, paymentId, orderId, cancellationId, amount, PaymentRefundStatus.REQUESTED,
                null, 0, now, now);
    }

    public static PaymentRefund restore(UUID id, UUID paymentId, UUID orderId, UUID cancellationId, Money amount,
                                        PaymentRefundStatus status, String reason, int retries, Instant createdAt,
                                        Instant updatedAt) {
        return new PaymentRefund(id, paymentId, orderId, cancellationId, amount, status, reason, retries, createdAt,
                updatedAt);
    }

    /** 같은 취소 건으로 다시 온 요청이 처음 요청과 같은가 (주문·금액). 다르면 데이터 불일치다 */
    public boolean matches(UUID orderId, Money amount) {
        return this.orderId.equals(orderId) && this.amount.equals(amount);
    }

    /** PG 부분 환불이 끝났다. @return 바뀌었으면 true (이미 끝났으면 false) */
    public boolean markRefunded(Instant now) {
        if (status == PaymentRefundStatus.REFUNDED) {
            return false;
        }
        status = PaymentRefundStatus.REFUNDED;
        reason = null;
        updatedAt = now;
        return true;
    }

    /**
     * PG 가 환불을 영구 거절했다 (ADR 0045). 옛 시도(attempt 가 지금 {@link #retries()} 와 다름)의 거절은 무시한다.
     *
     * @return 바뀌었으면 true
     */
    public boolean markRejected(int attempt, String reason, Instant now) {
        if (!isPending() || attempt != retries) {
            return false;
        }
        status = PaymentRefundStatus.FAILED;
        this.reason = reason == null || reason.length() <= Payment.REASON_MAX_LENGTH ? reason
                : reason.substring(0, Payment.REASON_MAX_LENGTH);
        updatedAt = now;
        return true;
    }

    /** 실패한 환불을 다시 대기로 돌린다. @return 바뀌었으면 true (실패한 환불이 아니면 false) */
    public boolean retry(Instant now) {
        if (status != PaymentRefundStatus.FAILED) {
            return false;
        }
        status = PaymentRefundStatus.REQUESTED;
        reason = null;
        retries++;
        updatedAt = now;
        return true;
    }

    public boolean isPending() {
        return status == PaymentRefundStatus.REQUESTED;
    }

    public UUID id() {
        return id;
    }

    public UUID paymentId() {
        return paymentId;
    }

    public UUID orderId() {
        return orderId;
    }

    public UUID cancellationId() {
        return cancellationId;
    }

    public Money amount() {
        return amount;
    }

    public PaymentRefundStatus status() {
        return status;
    }

    public String reason() {
        return reason;
    }

    public int retries() {
        return retries;
    }

    public Instant createdAt() {
        return createdAt;
    }

    public Instant updatedAt() {
        return updatedAt;
    }
}
