package com.klmin.commerce.searchservice.product.application.port.in;

import java.util.UUID;

/**
 * 재고 "살 수 있음 ↔ 품절" 전환 (inventory.events, ADR 0025)
 *
 * @param version inventory 의 availability version (상품별로 전환마다 1씩 오름)
 */
public record ApplyStockAvailabilityCommand(UUID productId, boolean inStock, long version) {
}
