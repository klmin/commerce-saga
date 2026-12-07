package com.klmin.commerce.orderservice.order.adapter.in.web;

import com.klmin.commerce.orderservice.order.domain.Order;
import com.klmin.commerce.orderservice.order.domain.OrderCancellation;
import com.klmin.commerce.orderservice.order.domain.ProductId;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

record OrderResponse(
        UUID orderId,
        UUID userId,
        String status,
        long totalAmount,
        long pointAmount,
        // 쿠폰 할인액과 쓴 쿠폰 (ADR 0028, 없으면 0·null). 결제 금액 = 총액 - 할인 - 포인트
        long couponDiscount,
        UUID userCouponId,
        long paidAmount,
        String cancelReason,
        List<Line> lines,
        Instant createdAt,
        Instant updatedAt,
        // 사용자가 취소를 요청한 시각 (없으면 null). 진행 중이면 화면이 "취소 요청됨"을 보인다 (ADR 0020)
        Instant cancelRequestedAt,
        // 완료 시각 (완료되지 않았으면 null)
        Instant completedAt,
        // 완료 후 취소·반품을 받는 마지막 시각 (완료 상태가 아니면 null, ADR 0024)
        Instant returnableUntil,
        // 취소 건 (요청 순, ADR 0024)
        List<Cancellation> cancellations) {

    /**
     * @param cancelled      부분 취소로 취소된 줄 (ADR 0024)
     * @param cancellationId 이 줄을 취소한 취소 건 (없으면 null)
     * @param discountShare  쿠폰 할인 중 이 줄의 몫. 이 줄을 취소하면 (줄 금액 - 몫) 을 돌려준다 (ADR 0028)
     */
    record Line(UUID productId, int quantity, long unitPrice, boolean cancelled, UUID cancellationId,
                long discountShare) {
    }

    /**
     * @param status       REQUESTED(환불·재고 반환 진행 중) 또는 COMPLETED
     * @param refundAmount 돌려주는 현금
     * @param refundPoint  돌려주는 포인트
     */
    record Cancellation(UUID cancellationId, List<UUID> productIds, long refundAmount, long refundPoint,
                        String reason, String status, Instant createdAt, Instant completedAt) {
    }

    /** 기한(returnableUntil) 없이. 기한은 {@link #from(Order, Duration)} */
    static OrderResponse from(Order order) {
        return from(order, null);
    }

    /** @param returnWindow 완료 후 취소·반품 기간 (null 이면 기한을 싣지 않는다) */
    static OrderResponse from(Order order, Duration returnWindow) {
        return new OrderResponse(order.id(), order.userId().value(), order.status().name(),
                order.totalAmount().value(), order.pointAmount().value(), order.couponDiscount().value(),
                order.userCouponId(), order.paidAmount().value(), order.cancelReason(),
                order.lines().stream()
                        .map(l -> new Line(l.productId().value(), l.quantity().value(), l.unitPrice().value(),
                                l.isCancelled(), l.cancellationId(), l.discountShare().value()))
                        .toList(),
                order.createdAt(), order.updatedAt(), order.cancelRequestedAt(), order.completedAt(),
                order.returnableUntil(returnWindow),
                order.cancellations().stream().map(c -> cancellation(order, c)).toList());
    }

    private static Cancellation cancellation(Order order, OrderCancellation c) {
        return new Cancellation(c.id(), order.productIdsOf(c.id()).stream().map(ProductId::value).toList(),
                c.refundAmount().value(), c.refundPoint().value(), c.reason(), c.status().name(), c.createdAt(),
                c.completedAt());
    }
}
