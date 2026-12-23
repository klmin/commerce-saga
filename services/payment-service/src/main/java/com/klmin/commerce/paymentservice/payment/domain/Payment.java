package com.klmin.commerce.paymentservice.payment.domain;

import com.klmin.commerce.paymentservice.common.error.DomainValidationException;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * 주문 하나의 결제 애그리거트 (orderId 당 하나).
 * <pre>
 * PG 승인       -> APPROVED
 * PG 거절       -> DECLINED
 * PG 타임아웃   -> UNKNOWN --(PG 조회)--> APPROVED | DECLINED
 * 결제 전 취소   -> CANCELLED
 * 취소 요청 + 승인(바로 또는 늦게) -> (PG 환불) -> REFUNDED | REFUND_FAILED --(운영자 재시도)--> 다시 환불
 * </pre>
 * 취소 요청({@link #requestCancel})은 상태와 따로 기록한다. UNKNOWN 에서 취소 요청을 받고 나중에 승인이 확인되면
 * 응답하지 않고 환불한다 (늦은 승인 자동 환불, ADR 0007).
 */
public final class Payment {

    public static final int REASON_MAX_LENGTH = 200;
    public static final int PAYMENT_KEY_MAX_LENGTH = 200;

    private final UUID id;
    private final UUID orderId;
    private final UUID userId;
    private final Money amount;
    private final Instant createdAt;
    // 사용자의 결제 인증 키 (ADR 0043). 결과를 모를 때 PG 조회에 쓴다. 가짜 PG 시절 결제·결제 전 취소는 null
    private final String paymentKey;
    private PaymentStatus status;
    private String transactionId;
    private String reason;
    private boolean cancelRequested;
    // 운영자가 실패한 환불을 다시 시도한 횟수. PG 멱등 키를 시도마다 다르게 한다 (ADR 0045)
    private int refundRetries;
    private Instant updatedAt;

    private Payment(UUID id, UUID orderId, UUID userId, Money amount, String paymentKey, PaymentStatus status,
                    String transactionId, String reason, boolean cancelRequested, int refundRetries, Instant createdAt,
                    Instant updatedAt) {
        this.id = Objects.requireNonNull(id, "id");
        this.orderId = Objects.requireNonNull(orderId, "orderId");
        if (!Objects.requireNonNull(amount, "amount").isPositive()) {
            throw new DomainValidationException("amount must be positive");
        }
        this.userId = Objects.requireNonNull(userId, "userId");
        this.amount = amount;
        if (paymentKey != null && (paymentKey.isBlank() || paymentKey.length() > PAYMENT_KEY_MAX_LENGTH)) {
            throw new DomainValidationException("paymentKey must be 1.." + PAYMENT_KEY_MAX_LENGTH + " characters");
        }
        this.paymentKey = paymentKey;
        this.status = Objects.requireNonNull(status, "status");
        this.transactionId = transactionId;
        this.reason = truncate(reason);
        this.cancelRequested = cancelRequested;
        this.refundRetries = refundRetries;
        this.createdAt = Objects.requireNonNull(createdAt, "createdAt");
        this.updatedAt = Objects.requireNonNull(updatedAt, "updatedAt");
    }

    public static Payment approved(UUID id, UUID orderId, UUID userId, Money amount, String paymentKey,
                                   String transactionId, Instant now) {
        return new Payment(id, orderId, userId, amount, paymentKey, PaymentStatus.APPROVED,
                Objects.requireNonNull(transactionId, "transactionId"), null, false, 0, now, now);
    }

    public static Payment declined(UUID id, UUID orderId, UUID userId, Money amount, String paymentKey,
                                   String reason, Instant now) {
        return new Payment(id, orderId, userId, amount, paymentKey, PaymentStatus.DECLINED, null, reason, false, 0, now, now);
    }

    /** PG 응답 타임아웃. 결과는 PG 조회로 확정한다 */
    public static Payment unknown(UUID id, UUID orderId, UUID userId, Money amount, String paymentKey,
                                  Instant now) {
        return new Payment(id, orderId, userId, amount, paymentKey, PaymentStatus.UNKNOWN, null, "PG result unknown", false,
                0, now, now);
    }

    /** 결제 기록이 없는데 취소가 옴 (Pay 가 아직 안 왔거나 DLT 로 감). 늦게 온 Pay 가 결제하지 않게 남긴다 */
    public static Payment cancelledBeforePayment(UUID id, UUID orderId, UUID userId, Money amount, Instant now) {
        return new Payment(id, orderId, userId, amount, null, PaymentStatus.CANCELLED, null, "cancelled before payment",
                true, 0, now, now);
    }

    public static Payment restore(UUID id, UUID orderId, UUID userId, Money amount, String paymentKey,
                                  PaymentStatus status, String transactionId, String reason, boolean cancelRequested,
                                  int refundRetries, Instant createdAt, Instant updatedAt) {
        return new Payment(id, orderId, userId, amount, paymentKey, status, transactionId, reason, cancelRequested,
                refundRetries, createdAt, updatedAt);
    }

    /**
     * PG 조회로 UNKNOWN 을 확정한다.
     *
     * @return 바뀌었으면 true. 이미 확정됐으면 false
     */
    public boolean resolve(boolean approved, String transactionId, String reason, Instant now) {
        if (status != PaymentStatus.UNKNOWN) {
            return false;
        }
        if (approved) {
            status = PaymentStatus.APPROVED;
            this.transactionId = Objects.requireNonNull(transactionId, "transactionId");
            this.reason = null;
        } else {
            status = PaymentStatus.DECLINED;
            this.reason = truncate(reason);
        }
        updatedAt = now;
        return true;
    }

    /**
     * 주문 쪽 취소 요청을 기록한다. 승인됐거나(지금 또는 나중에) 하면 환불 대상이 된다({@link #needsRefund}).
     *
     * @return 처음 요청이면 true
     */
    public boolean requestCancel(Instant now) {
        if (cancelRequested) {
            return false;
        }
        cancelRequested = true;
        updatedAt = now;
        return true;
    }

    /** 취소 요청을 받았는데 승인 상태: PG 환불이 필요하다 */
    public boolean needsRefund() {
        return cancelRequested && status == PaymentStatus.APPROVED;
    }

    /** PG 환불이 끝났다. 실패로 적은 뒤에 다른 인스턴스의 성공이 와도 돈은 돌아갔으므로 반영한다. @return 바뀌었으면 true */
    public boolean refunded(Instant now) {
        if (!needsRefund() && status != PaymentStatus.REFUND_FAILED) {
            return false;
        }
        status = PaymentStatus.REFUNDED;
        reason = "refunded: order cancelled";
        updatedAt = now;
        return true;
    }

    /**
     * PG 가 환불을 영구 거절했다. 다시 시도할 때까지 보정 대상이 아니다.
     *
     * @param attempt 거절된 시도({@link #refundRetries()}). 그 사이 운영자가 다시 시도했으면 옛 시도의 거절이라 무시한다
     * @return 바뀌었으면 true
     */
    public boolean refundRejected(int attempt, String reason, Instant now) {
        if (!needsRefund() || attempt != refundRetries) {
            return false;
        }
        status = PaymentStatus.REFUND_FAILED;
        this.reason = truncate(reason);
        updatedAt = now;
        return true;
    }

    /** 실패한 환불을 다시 대기로 돌린다. @return 바뀌었으면 true (실패한 환불이 아니면 false) */
    public boolean retryRefund(Instant now) {
        if (status != PaymentStatus.REFUND_FAILED) {
            return false;
        }
        status = PaymentStatus.APPROVED;
        reason = null;
        refundRetries++;
        updatedAt = now;
        return true;
    }

    /**
     * 완료된 주문의 부분 환불을 받을 수 있는지 검사한다 (ADR 0024). 승인된 결제이고 통째 취소 요청이 없어야 하며,
     * 앞선 부분 환불 합 + 이번 금액이 결제 금액을 넘으면 안 된다.
     *
     * @param alreadyRefunded 이 결제의 앞선 부분 환불 합 (결제 행을 잠근 트랜잭션에서 구한 값)
     * @throws DomainValidationException 받을 수 없음
     */
    public void checkPartialRefund(Money alreadyRefunded, Money refund) {
        Objects.requireNonNull(alreadyRefunded, "alreadyRefunded");
        if (!Objects.requireNonNull(refund, "refund").isPositive()) {
            throw new DomainValidationException("refund amount must be positive");
        }
        if (status != PaymentStatus.APPROVED || cancelRequested) {
            throw new DomainValidationException(
                    "partial refund needs an approved payment: status=" + status + ", cancelRequested=" + cancelRequested);
        }
        // 더하지 않고 남은 금액과 비교한다(합이 long 을 넘쳐 ArithmeticException 이 나면 재시도 불가로 분류되지 않는다).
        // 둘 다 0 이상이라 뺄셈은 넘치지 않는다
        if (refund.value() > amount.value() - alreadyRefunded.value()) {
            throw new DomainValidationException("refund exceeds payment: amount=" + amount.value()
                    + ", alreadyRefunded=" + alreadyRefunded.value() + ", refund=" + refund.value());
        }
    }

    public boolean isApproved() {
        return status == PaymentStatus.APPROVED;
    }

    public boolean isOwnedBy(UUID userId) {
        return this.userId.equals(userId);
    }

    private static String truncate(String reason) {
        if (reason == null || reason.isBlank()) {
            return null;
        }
        String trimmed = reason.strip();
        return trimmed.length() > REASON_MAX_LENGTH ? trimmed.substring(0, REASON_MAX_LENGTH) : trimmed;
    }

    public UUID id() {
        return id;
    }

    public UUID orderId() {
        return orderId;
    }

    public UUID userId() {
        return userId;
    }

    public Money amount() {
        return amount;
    }

    public String paymentKey() {
        return paymentKey;
    }

    public PaymentStatus status() {
        return status;
    }

    public String transactionId() {
        return transactionId;
    }

    public String reason() {
        return reason;
    }

    public boolean cancelRequested() {
        return cancelRequested;
    }

    public int refundRetries() {
        return refundRetries;
    }

    public Instant createdAt() {
        return createdAt;
    }

    public Instant updatedAt() {
        return updatedAt;
    }
}
