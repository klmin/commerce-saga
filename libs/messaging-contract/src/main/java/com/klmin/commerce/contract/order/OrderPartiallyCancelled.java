package com.klmin.commerce.contract.order;

import java.util.List;
import java.util.UUID;

/**
 * 이벤트(order.events): 완료된 주문의 일부 줄이 취소됐다 (환불·재고 반환까지 끝남, ADR 0024).
 * 마지막 줄까지 취소돼 주문이 취소되면 이 이벤트가 아니라 {@link OrderCancelled}(afterCompletion = true)만 낸다.
 *
 * @param cancellationId 주문의 취소 건 id
 * @param productIds     취소된 줄의 상품 id
 * @param refundAmount   돌려준 현금
 * @param refundPoint    돌려준 포인트
 */
public record OrderPartiallyCancelled(UUID orderId, UUID userId, UUID cancellationId, List<UUID> productIds,
                                      long refundAmount, long refundPoint) {

    public static final String TYPE = "OrderPartiallyCancelled";

    public OrderPartiallyCancelled {
        productIds = productIds == null ? null : List.copyOf(productIds);
    }
}
