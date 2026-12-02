package com.klmin.commerce.orderservice.order.application.port.in;

import com.klmin.commerce.orderservice.order.domain.Order;

import java.util.UUID;

/**
 * @param cancellationId 만든(또는 같은 요청으로 이미 진행 중인) 취소 건
 */
public record RequestPartialCancelResult(Order order, UUID cancellationId) {
}
