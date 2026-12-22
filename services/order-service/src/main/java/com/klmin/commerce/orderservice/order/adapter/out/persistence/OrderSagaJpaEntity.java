package com.klmin.commerce.orderservice.order.adapter.out.persistence;

import com.klmin.commerce.orderservice.order.domain.SagaState;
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
@Table(name = "order_sagas")
class OrderSagaJpaEntity {

    @Id
    @Column(name = "order_id")
    private UUID orderId;

    @Column(name = "user_id", nullable = false)
    private UUID userId;

    @Column(name = "point_amount", nullable = false)
    private long pointAmount;

    @Column(name = "paid_amount", nullable = false)
    private long paidAmount;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 30)
    private SagaState state;

    @Column(name = "point_used", nullable = false)
    private boolean pointUsed;

    // 쿠폰 할인액과 쿠폰 사용 응답을 받았는지 (ADR 0028)
    @Column(name = "coupon_discount", nullable = false)
    private long couponDiscount;

    @Column(name = "coupon_used", nullable = false)
    private boolean couponUsed;

    @Column(name = "failure_reason", length = 200)
    private String failureReason;

    @Column(name = "step_resends", nullable = false)
    private int stepResends;

    @Column(name = "cancel_requested", nullable = false)
    private boolean cancelRequested;

    @Column(name = "after_completion", nullable = false)
    private boolean afterCompletion;

    // 지금 처리 중인 취소 건 (ADR 0024). 부분 취소 단계가 아니면 null
    @Column(name = "current_cancellation_id")
    private UUID currentCancellationId;

    @Column(name = "current_refund_amount")
    private Long currentRefundAmount;

    @Column(name = "current_refund_point")
    private Long currentRefundPoint;

    @Column(name = "current_cancels_rest", nullable = false)
    private boolean currentCancelsRest;

    /** 받은 결제 인증의 키 (ADR 0043). 결제 단계의 Pay 재전송과 같은 결제 인증의 재요청 확인에 쓴다 */
    @Column(name = "payment_key", length = 200)
    private String paymentKey;

    /** 결제 인증 대기를 벗어난 시각 (ADR 0043). 그 뒤 단계의 멈춘 Saga 지표 나이를 이때부터 잰다 */
    @Column(name = "awaiting_payment_ended_at")
    private Instant awaitingPaymentEndedAt;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    // Saga 를 마지막으로 바꾼 처리의 trace 문맥 (ADR 0022)
    @Column(length = 55)
    private String traceparent;

    // null 이면 새 엔티티로 보고 persist 한다
    @Version
    private Long version;

    @ElementCollection
    @CollectionTable(name = "order_saga_history", joinColumns = @JoinColumn(name = "order_id"))
    @OrderColumn(name = "seq")
    private List<SagaHistoryEmbeddable> history = new ArrayList<>();

    protected OrderSagaJpaEntity() {
    }

    OrderSagaJpaEntity(UUID orderId, UUID userId, long pointAmount, long paidAmount, long couponDiscount,
                       SagaState state, boolean pointUsed, String failureReason, int stepResends, Instant createdAt,
                       Instant updatedAt, String traceparent, List<SagaHistoryEmbeddable> history) {
        this.orderId = orderId;
        this.userId = userId;
        this.pointAmount = pointAmount;
        this.paidAmount = paidAmount;
        this.couponDiscount = couponDiscount;
        this.state = state;
        this.pointUsed = pointUsed;
        this.failureReason = failureReason;
        this.stepResends = stepResends;
        this.createdAt = createdAt;
        this.updatedAt = updatedAt;
        this.traceparent = traceparent;
        this.history = new ArrayList<>(history);
    }

    /** 진행 기록은 뒤에 붙기만 하므로 저장된 것 이후의 항목만 추가한다. trace 문맥은 지금 것이 있을 때만 바꾼다 */
    void change(SagaState state, boolean pointUsed, boolean couponUsed, String failureReason, int stepResends,
                boolean cancelRequested, boolean afterCompletion, Instant updatedAt, String traceparent,
                List<SagaHistoryEmbeddable> fullHistory) {
        this.couponUsed = couponUsed;
        if (traceparent != null) {
            this.traceparent = traceparent;
        }
        this.cancelRequested = cancelRequested;
        this.afterCompletion = afterCompletion;
        this.state = state;
        this.pointUsed = pointUsed;
        this.failureReason = failureReason;
        this.stepResends = stepResends;
        this.updatedAt = updatedAt;
        for (int i = history.size(); i < fullHistory.size(); i++) {
            history.add(fullHistory.get(i));
        }
    }

    /** 지금 처리 중인 취소 건 (ADR 0024). 없으면 모두 null·false */
    void changeCurrentCancel(UUID cancellationId, Long refundAmount, Long refundPoint, boolean cancelsRest) {
        this.currentCancellationId = cancellationId;
        this.currentRefundAmount = refundAmount;
        this.currentRefundPoint = refundPoint;
        this.currentCancelsRest = cancelsRest;
    }

    UUID getCurrentCancellationId() {
        return currentCancellationId;
    }

    Long getCurrentRefundAmount() {
        return currentRefundAmount;
    }

    Long getCurrentRefundPoint() {
        return currentRefundPoint;
    }

    boolean isCurrentCancelsRest() {
        return currentCancelsRest;
    }

    void changePayment(String paymentKey, Instant awaitingPaymentEndedAt) {
        this.paymentKey = paymentKey;
        this.awaitingPaymentEndedAt = awaitingPaymentEndedAt;
    }

    String getPaymentKey() {
        return paymentKey;
    }

    UUID getOrderId() {
        return orderId;
    }

    UUID getUserId() {
        return userId;
    }

    long getPointAmount() {
        return pointAmount;
    }

    long getPaidAmount() {
        return paidAmount;
    }

    SagaState getState() {
        return state;
    }

    long getCouponDiscount() {
        return couponDiscount;
    }

    boolean isCouponUsed() {
        return couponUsed;
    }

    boolean isPointUsed() {
        return pointUsed;
    }

    String getFailureReason() {
        return failureReason;
    }

    int getStepResends() {
        return stepResends;
    }

    boolean isCancelRequested() {
        return cancelRequested;
    }

    boolean isAfterCompletion() {
        return afterCompletion;
    }

    Instant getCreatedAt() {
        return createdAt;
    }

    Instant getUpdatedAt() {
        return updatedAt;
    }

    List<SagaHistoryEmbeddable> getHistory() {
        return history;
    }
}
