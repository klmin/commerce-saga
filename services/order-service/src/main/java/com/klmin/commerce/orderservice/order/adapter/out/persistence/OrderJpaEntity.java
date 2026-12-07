package com.klmin.commerce.orderservice.order.adapter.out.persistence;

import com.klmin.commerce.orderservice.order.domain.OrderStatus;
import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.OrderColumn;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

@Entity
@Table(name = "orders")
class OrderJpaEntity {

    @Id
    private UUID id;

    @Column(name = "user_id", nullable = false)
    private UUID userId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private OrderStatus status;

    @Column(name = "total_amount", nullable = false)
    private long totalAmount;

    @Column(name = "point_amount", nullable = false)
    private long pointAmount;

    // 쓴 쿠폰과 할인액 (ADR 0028). 쿠폰이 없으면 null·0
    @Column(name = "user_coupon_id")
    private UUID userCouponId;

    @Column(name = "coupon_discount", nullable = false)
    private long couponDiscount;

    @Column(name = "cancel_reason", length = 200)
    private String cancelReason;

    @Column(name = "cancel_requested_at")
    private Instant cancelRequestedAt;

    // 완료 시각 (ADR 0024, 완료 후 취소·반품 기한의 시작)
    @Column(name = "completed_at")
    private Instant completedAt;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    // 동시에 같은 주문 상태를 바꾸면(중복 응답 동시 처리 등) 한쪽이 실패하고 메시지가 재처리된다.
    // null 이면 새 엔티티로 보고 persist 한다
    @Version
    private Long version;

    @ElementCollection
    @CollectionTable(name = "order_lines", joinColumns = @JoinColumn(name = "order_id"))
    @OrderColumn(name = "line_no")
    private List<OrderLineEmbeddable> lines = new ArrayList<>();

    protected OrderJpaEntity() {
    }

    OrderJpaEntity(UUID id, UUID userId, OrderStatus status, long totalAmount, long pointAmount, UUID userCouponId,
                   long couponDiscount, String cancelReason, Instant createdAt, Instant updatedAt,
                   List<OrderLineEmbeddable> lines) {
        this.id = id;
        this.userId = userId;
        this.status = status;
        this.totalAmount = totalAmount;
        this.pointAmount = pointAmount;
        this.userCouponId = userCouponId;
        this.couponDiscount = couponDiscount;
        this.cancelReason = cancelReason;
        this.createdAt = createdAt;
        this.updatedAt = updatedAt;
        this.lines = new ArrayList<>(lines);
    }

    void changeStatus(OrderStatus status, String cancelReason, Instant cancelRequestedAt, Instant completedAt,
                      Instant updatedAt) {
        this.status = status;
        this.cancelReason = cancelReason;
        this.cancelRequestedAt = cancelRequestedAt;
        this.completedAt = completedAt;
        this.updatedAt = updatedAt;
    }

    /** 줄의 취소 건 표시만 바뀐다 (ADR 0024). 바뀐 줄만 갈아 끼워 그 줄만 UPDATE 된다 */
    void changeLineCancellations(List<UUID> cancellationIds) {
        if (cancellationIds.size() != lines.size()) {
            throw new IllegalStateException("order lines changed: " + id);
        }
        for (int i = 0; i < lines.size(); i++) {
            OrderLineEmbeddable line = lines.get(i);
            if (!java.util.Objects.equals(line.getCancellationId(), cancellationIds.get(i))) {
                lines.set(i, new OrderLineEmbeddable(line.getProductId(), line.getQuantity(), line.getUnitPrice(),
                        line.getDiscountShare(), cancellationIds.get(i)));
            }
        }
    }

    Instant getCancelRequestedAt() {
        return cancelRequestedAt;
    }

    Instant getCompletedAt() {
        return completedAt;
    }

    UUID getId() {
        return id;
    }

    UUID getUserId() {
        return userId;
    }

    OrderStatus getStatus() {
        return status;
    }

    long getTotalAmount() {
        return totalAmount;
    }

    long getPointAmount() {
        return pointAmount;
    }

    UUID getUserCouponId() {
        return userCouponId;
    }

    long getCouponDiscount() {
        return couponDiscount;
    }

    String getCancelReason() {
        return cancelReason;
    }

    Instant getCreatedAt() {
        return createdAt;
    }

    Instant getUpdatedAt() {
        return updatedAt;
    }

    List<OrderLineEmbeddable> getLines() {
        return lines;
    }
}
