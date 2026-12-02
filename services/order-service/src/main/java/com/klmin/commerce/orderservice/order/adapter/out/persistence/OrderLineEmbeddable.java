package com.klmin.commerce.orderservice.order.adapter.out.persistence;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;

import java.util.UUID;

@Embeddable
class OrderLineEmbeddable {

    @Column(name = "product_id", nullable = false)
    private UUID productId;

    @Column(nullable = false)
    private int quantity;

    @Column(name = "unit_price", nullable = false)
    private long unitPrice;

    // 이 줄을 취소한 취소 건 (ADR 0024). 취소 전이면 null
    @Column(name = "cancellation_id")
    private UUID cancellationId;

    protected OrderLineEmbeddable() {
    }

    OrderLineEmbeddable(UUID productId, int quantity, long unitPrice, UUID cancellationId) {
        this.productId = productId;
        this.quantity = quantity;
        this.unitPrice = unitPrice;
        this.cancellationId = cancellationId;
    }

    UUID getProductId() {
        return productId;
    }

    int getQuantity() {
        return quantity;
    }

    long getUnitPrice() {
        return unitPrice;
    }

    UUID getCancellationId() {
        return cancellationId;
    }
}
