package com.klmin.commerce.orderservice.order.adapter.in.web;

import com.klmin.commerce.orderservice.order.application.port.in.OrderSummaryResult;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

record OrderSummaryResponse(
        UUID orderId,
        String status,
        long totalAmount,
        long pointAmount,
        // 쿠폰 할인액 (ADR 0028, 없으면 0)
        long couponDiscount,
        long paidAmount,
        String cancelReason,
        List<OrderResponse.Line> lines,
        Instant createdAt,
        Instant updatedAt,
        Instant cancelRequestedAt,
        // 사용자의 결제를 기다리는 중: 목록이 "진행 중"과 나눠 "결제 대기"로 보인다 (ADR 0043)
        boolean awaitingPayment) {

    static OrderSummaryResponse from(OrderSummaryResult s) {
        return new OrderSummaryResponse(s.orderId(), s.status(), s.totalAmount(), s.pointAmount(), s.couponDiscount(),
                s.paidAmount(),
                s.cancelReason(),
                s.lines().stream().map(l -> new OrderResponse.Line(l.productId(), l.quantity(), l.unitPrice(),
                        l.cancellationId() != null, l.cancellationId(), l.discountShare())).toList(),
                s.createdAt(), s.updatedAt(), s.cancelRequestedAt(), s.awaitingPayment());
    }
}
