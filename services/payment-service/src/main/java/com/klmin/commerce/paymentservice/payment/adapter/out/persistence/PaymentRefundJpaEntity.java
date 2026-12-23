package com.klmin.commerce.paymentservice.payment.adapter.out.persistence;

import com.klmin.commerce.paymentservice.payment.domain.PaymentRefundStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "payment_refunds")
class PaymentRefundJpaEntity {

    @Id
    private UUID id;

    @Column(name = "payment_id", nullable = false)
    private UUID paymentId;

    @Column(name = "order_id", nullable = false)
    private UUID orderId;

    @Column(name = "cancellation_id", nullable = false, unique = true)
    private UUID cancellationId;

    @Column(nullable = false)
    private long amount;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private PaymentRefundStatus status;

    // PG 거절 사유와 운영자가 다시 시도한 횟수 (ADR 0045)
    @Column(length = 200)
    private String reason;

    @Column(nullable = false)
    private int retries;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    // 환불을 요청한 처리의 trace 문맥 (ADR 0022)
    @Column(length = 55)
    private String traceparent;

    protected PaymentRefundJpaEntity() {
    }

    PaymentRefundJpaEntity(UUID id, UUID paymentId, UUID orderId, UUID cancellationId, long amount,
                           PaymentRefundStatus status, String reason, int retries, Instant createdAt, Instant updatedAt,
                           String traceparent) {
        this.id = id;
        this.paymentId = paymentId;
        this.orderId = orderId;
        this.cancellationId = cancellationId;
        this.amount = amount;
        this.status = status;
        this.reason = reason;
        this.retries = retries;
        this.createdAt = createdAt;
        this.updatedAt = updatedAt;
        this.traceparent = traceparent;
    }

    void change(PaymentRefundStatus status, String reason, int retries, Instant updatedAt) {
        this.status = status;
        this.reason = reason;
        this.retries = retries;
        this.updatedAt = updatedAt;
    }

    UUID getId() {
        return id;
    }

    UUID getPaymentId() {
        return paymentId;
    }

    UUID getOrderId() {
        return orderId;
    }

    UUID getCancellationId() {
        return cancellationId;
    }

    long getAmount() {
        return amount;
    }

    PaymentRefundStatus getStatus() {
        return status;
    }

    String getReason() {
        return reason;
    }

    int getRetries() {
        return retries;
    }

    Instant getCreatedAt() {
        return createdAt;
    }

    Instant getUpdatedAt() {
        return updatedAt;
    }
}
