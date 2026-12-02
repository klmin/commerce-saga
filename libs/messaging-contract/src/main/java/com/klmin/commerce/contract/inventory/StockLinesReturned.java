package com.klmin.commerce.contract.inventory;

import java.util.UUID;

/**
 * 응답(inventory -> order): 취소 건의 줄을 가용 재고로 돌려받았다 (ADR 0024).
 * 오케스트레이터는 지금 처리 중인 취소 건과 cancellationId 가 다르면 무시한다.
 */
public record StockLinesReturned(UUID orderId, UUID cancellationId) {

    public static final String TYPE = "StockLinesReturned";
}
