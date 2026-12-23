package com.klmin.commerce.orderservice.order.application.port.in;

import com.klmin.commerce.orderservice.order.domain.RefundStatus;

import java.time.Instant;
import java.util.UUID;

/**
 * 주문의 환불 하나 (조회 전용 DTO).
 *
 * @param cancellationId 부분 취소·반품의 취소 건 id. 주문 전체 환불이면 null
 */
public record OrderRefundResult(UUID cancellationId, long amount, RefundStatus status, Instant updatedAt) {
}
