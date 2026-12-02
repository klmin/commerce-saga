package com.klmin.commerce.orderservice.order.adapter.in.web;

import com.klmin.commerce.orderservice.order.application.port.in.RequestPartialCancelCommand;
import com.klmin.commerce.orderservice.order.domain.Order;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.List;
import java.util.UUID;

/**
 * 완료된 주문의 상품을 골라 취소·반품 (ADR 0024). 중복·주문에 없는 상품은 도메인이 400 으로 거른다.
 *
 * @param productIds 취소할 줄의 상품 id (줄 통째로)
 * @param reason     사유 (선택)
 */
record PartialCancelRequest(
        @NotEmpty @Size(max = Order.MAX_LINES) List<@NotNull UUID> productIds,
        @Size(max = Order.CANCEL_REASON_MAX_LENGTH) String reason) {

    RequestPartialCancelCommand toCommand(UUID orderId, UUID userId) {
        return new RequestPartialCancelCommand(orderId, userId, productIds, reason);
    }
}
