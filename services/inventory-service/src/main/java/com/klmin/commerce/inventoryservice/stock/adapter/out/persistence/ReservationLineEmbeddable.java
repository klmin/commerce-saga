package com.klmin.commerce.inventoryservice.stock.adapter.out.persistence;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;

import java.util.UUID;

@Embeddable
class ReservationLineEmbeddable {

    @Column(name = "product_id", nullable = false)
    private UUID productId;

    @Column(nullable = false)
    private int quantity;

    // 완료된 주문의 부분 취소로 돌려받았으면 그 취소 건 id (ADR 0024, V9). 없으면 null
    @Column(name = "returned_cancellation_id")
    private UUID returnedCancellationId;

    protected ReservationLineEmbeddable() {
    }

    ReservationLineEmbeddable(UUID productId, int quantity, UUID returnedCancellationId) {
        this.productId = productId;
        this.quantity = quantity;
        this.returnedCancellationId = returnedCancellationId;
    }

    UUID getProductId() {
        return productId;
    }

    int getQuantity() {
        return quantity;
    }

    UUID getReturnedCancellationId() {
        return returnedCancellationId;
    }

    void markReturned(UUID cancellationId) {
        this.returnedCancellationId = cancellationId;
    }
}
