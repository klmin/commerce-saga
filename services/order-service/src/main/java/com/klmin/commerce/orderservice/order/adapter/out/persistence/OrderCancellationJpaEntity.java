package com.klmin.commerce.orderservice.order.adapter.out.persistence;

import com.klmin.commerce.orderservice.order.domain.OrderCancellation;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

/** 취소 건 (Order 애그리거트의 일부, ADR 0024). 주문 어댑터만 읽고 쓴다 */
@Entity
@Table(name = "order_cancellations")
class OrderCancellationJpaEntity {

    @Id
    private UUID id;

    @Column(name = "order_id", nullable = false)
    private UUID orderId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private OrderCancellation.Status status;

    @Column(name = "refund_amount", nullable = false)
    private long refundAmount;

    @Column(name = "refund_point", nullable = false)
    private long refundPoint;

    @Column(length = 200)
    private String reason;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "completed_at")
    private Instant completedAt;

    protected OrderCancellationJpaEntity() {
    }

    OrderCancellationJpaEntity(UUID orderId, OrderCancellation c) {
        this.id = c.id();
        this.orderId = orderId;
        this.status = c.status();
        this.refundAmount = c.refundAmount().value();
        this.refundPoint = c.refundPoint().value();
        this.reason = c.reason();
        this.createdAt = c.createdAt();
        this.completedAt = c.completedAt();
    }

    /** 금액·사유는 요청 때 정해져 바뀌지 않는다. 상태와 완료 시각만 옮긴다 */
    void change(OrderCancellation c) {
        this.status = c.status();
        this.completedAt = c.completedAt();
    }

    UUID getId() {
        return id;
    }

    OrderCancellation.Status getStatus() {
        return status;
    }

    long getRefundAmount() {
        return refundAmount;
    }

    long getRefundPoint() {
        return refundPoint;
    }

    String getReason() {
        return reason;
    }

    Instant getCreatedAt() {
        return createdAt;
    }

    Instant getCompletedAt() {
        return completedAt;
    }
}
