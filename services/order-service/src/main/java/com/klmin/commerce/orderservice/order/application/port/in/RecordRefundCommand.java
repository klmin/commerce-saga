package com.klmin.commerce.orderservice.order.application.port.in;

import com.klmin.commerce.orderservice.order.domain.RefundStatus;

import java.util.Objects;
import java.util.UUID;

/**
 * 결제 서비스가 알린 환불 상태.
 *
 * @param cancellationId 부분 취소·반품의 취소 건 id. 주문 전체 환불이면 null
 * @param reason         PG 거절 사유 (FAILED 일 때만)
 */
public record RecordRefundCommand(UUID orderId, UUID cancellationId, long amount, RefundStatus status, String reason) {

    public RecordRefundCommand {
        Objects.requireNonNull(orderId, "orderId");
        Objects.requireNonNull(status, "status");
    }
}
