package com.klmin.commerce.orderservice.order.domain;

import java.util.Optional;
import java.util.UUID;

/**
 * 알린 상품의 최근 판매 수량 (ADR 0064)
 *
 * @param version 수량이 바뀔 때마다 1씩 오른다. 0 이면 아직 알린 적이 없다
 */
public record ProductSales(UUID productId, long quantity, long version) {

    /** 수량이 달라졌으면 다음 version, 같으면 빈 값 */
    public Optional<ProductSales> changedTo(long now) {
        return now == quantity ? Optional.empty() : Optional.of(new ProductSales(productId, now, version + 1));
    }
}
