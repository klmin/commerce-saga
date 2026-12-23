package com.klmin.commerce.paymentservice.payment.adapter.out.persistence;

import com.klmin.commerce.paymentservice.payment.domain.PaymentStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "payments")
class PaymentJpaEntity {

    @Id
    private UUID id;

    @Column(name = "order_id", nullable = false, unique = true)
    private UUID orderId;

    @Column(name = "user_id", nullable = false)
    private UUID userId;

    @Column(nullable = false)
    private long amount;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private PaymentStatus status;

    @Column(name = "payment_key", length = 200, updatable = false)
    private String paymentKey;

    @Column(name = "transaction_id", length = 200)
    private String transactionId;

    @Column(length = 200)
    private String reason;

    @Column(name = "cancel_requested", nullable = false)
    private boolean cancelRequested;

    // 운영자가 실패한 환불을 다시 시도한 횟수 (ADR 0045)
    @Column(name = "refund_retries", nullable = false)
    private int refundRetries;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    // 결제를 마지막으로 바꾼 처리의 trace 문맥 (ADR 0022)
    @Column(length = 55)
    private String traceparent;

    protected PaymentJpaEntity() {
    }

    PaymentJpaEntity(UUID id, UUID orderId, UUID userId, long amount, String paymentKey, PaymentStatus status,
                     String transactionId,
                     String reason, boolean cancelRequested, int refundRetries, Instant createdAt, Instant updatedAt,
                     String traceparent) {
        this.id = id;
        this.orderId = orderId;
        this.userId = userId;
        this.amount = amount;
        this.paymentKey = paymentKey;
        this.status = status;
        this.transactionId = transactionId;
        this.reason = reason;
        this.cancelRequested = cancelRequested;
        this.refundRetries = refundRetries;
        this.createdAt = createdAt;
        this.updatedAt = updatedAt;
        this.traceparent = traceparent;
    }

    /** trace 문맥은 지금 것이 있을 때만 바꾼다 */
    void change(PaymentStatus status, String transactionId, String reason, boolean cancelRequested, int refundRetries,
                Instant updatedAt, String traceparent) {
        if (traceparent != null) {
            this.traceparent = traceparent;
        }
        this.status = status;
        this.transactionId = transactionId;
        this.reason = reason;
        this.cancelRequested = cancelRequested;
        this.refundRetries = refundRetries;
        this.updatedAt = updatedAt;
    }

    String getPaymentKey() {
        return paymentKey;
    }

    UUID getId() {
        return id;
    }

    UUID getOrderId() {
        return orderId;
    }

    UUID getUserId() {
        return userId;
    }

    long getAmount() {
        return amount;
    }

    PaymentStatus getStatus() {
        return status;
    }

    String getTransactionId() {
        return transactionId;
    }

    String getReason() {
        return reason;
    }

    boolean isCancelRequested() {
        return cancelRequested;
    }

    int getRefundRetries() {
        return refundRetries;
    }

    Instant getCreatedAt() {
        return createdAt;
    }

    Instant getUpdatedAt() {
        return updatedAt;
    }
}
