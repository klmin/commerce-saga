package com.klmin.commerce.orderservice.order.application.port.in;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** 주문 목록 한 줄 (조회 전용 DTO, 애그리거트를 거치지 않는다) */
public record OrderSummaryResult(
        UUID orderId,
        String status,
        long totalAmount,
        long pointAmount,
        String cancelReason,
        List<Line> lines,
        Instant createdAt,
        Instant updatedAt,
        Instant cancelRequestedAt,
        // 쿠폰 할인액 (ADR 0028, 없으면 0)
        long couponDiscount,
        // 사용자의 결제를 기다리는 중 (ADR 0043)
        boolean awaitingPayment) {

    public OrderSummaryResult {
        lines = List.copyOf(lines);
    }

    /** 쿠폰이 없고 결제를 기다리지 않는 주문 */
    public OrderSummaryResult(UUID orderId, String status, long totalAmount, long pointAmount, String cancelReason,
                              List<Line> lines, Instant createdAt, Instant updatedAt, Instant cancelRequestedAt) {
        this(orderId, status, totalAmount, pointAmount, cancelReason, lines, createdAt, updatedAt, cancelRequestedAt,
                0L, false);
    }

    /** 취소 요청이 없는 주문 */
    public OrderSummaryResult(UUID orderId, String status, long totalAmount, long pointAmount, String cancelReason,
                              List<Line> lines, Instant createdAt, Instant updatedAt) {
        this(orderId, status, totalAmount, pointAmount, cancelReason, lines, createdAt, updatedAt, null);
    }

    public long paidAmount() {
        return totalAmount - couponDiscount - pointAmount;
    }

    /**
     * @param cancellationId 부분 취소로 이 줄을 취소한 취소 건 (ADR 0024, 없으면 null)
     * @param discountShare  쿠폰 할인 중 이 줄의 몫 (ADR 0028)
     */
    public record Line(UUID productId, int quantity, long unitPrice, UUID cancellationId, long discountShare) {

        public Line(UUID productId, int quantity, long unitPrice, UUID cancellationId) {
            this(productId, quantity, unitPrice, cancellationId, 0L);
        }

        public Line(UUID productId, int quantity, long unitPrice) {
            this(productId, quantity, unitPrice, null, 0L);
        }
    }
}
