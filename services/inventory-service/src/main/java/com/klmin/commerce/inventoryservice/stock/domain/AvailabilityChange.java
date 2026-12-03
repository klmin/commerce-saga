package com.klmin.commerce.inventoryservice.stock.domain;

import java.util.Objects;

/**
 * 상품의 "살 수 있음 ↔ 품절" 전환 (ADR 0025). 가용 재고가 0 이 되거나 0 에서 올라갈 때만 생긴다.
 *
 * @param inStock 전환 뒤 가용 재고가 0 보다 큰가
 * @param version 상품별로 전환마다 1씩 오르는 값. 재고 행 락 안에서 올라가 커밋 순서와 같다
 */
public record AvailabilityChange(ProductId productId, boolean inStock, long version) {

    public AvailabilityChange {
        Objects.requireNonNull(productId, "productId");
        if (version < 1) {
            throw new IllegalArgumentException("availability version must be positive");
        }
    }
}
