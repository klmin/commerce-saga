package com.klmin.commerce.productservice.product.domain;

import java.time.Instant;
import java.util.Objects;
import java.util.Optional;

/** 상세 정보 변경 한 건 (관리 이력). product 는 바꿀 때의 상품 값(상세 정보를 바꿔도 그대로다) */
public record ProductDetailChange(
        ProductId productId,
        ProductSnapshot product,
        ProductDetail before,
        ProductDetail after,
        UserId changedBy,
        Instant changedAt) {

    public ProductDetailChange {
        Objects.requireNonNull(productId, "productId");
        Objects.requireNonNull(product, "product");
        Objects.requireNonNull(before, "before");
        Objects.requireNonNull(after, "after");
        Objects.requireNonNull(changedBy, "changedBy");
        Objects.requireNonNull(changedAt, "changedAt");
    }

    /** 값이 실제로 바뀐 때만 */
    public static Optional<ProductDetailChange> between(
            Product product, ProductDetail before, ProductDetail after, UserId changedBy, Instant now) {
        return after.equals(before)
                ? Optional.empty()
                : Optional.of(new ProductDetailChange(product.id(), product.snapshot(), before, after, changedBy, now));
    }
}
