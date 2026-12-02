package com.klmin.commerce.inventoryservice.stock.application.port.in;

import java.util.List;
import java.util.UUID;

/** 부분 취소의 재고 반환 요청 (ADR 0024). 취소 건 id·상품 목록(비어 있지 않음, null 없음)은 리스너가 먼저 검사한다 */
public record ReturnStockLinesCommand(UUID orderId, UUID cancellationId, List<UUID> productIds) {

    public ReturnStockLinesCommand {
        productIds = List.copyOf(productIds);
    }
}
