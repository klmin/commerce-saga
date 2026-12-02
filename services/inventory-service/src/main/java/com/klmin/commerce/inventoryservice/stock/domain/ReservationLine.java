package com.klmin.commerce.inventoryservice.stock.domain;

import java.util.Objects;
import java.util.UUID;

/**
 * 예약 줄 (상품 하나).
 *
 * @param returnedBy 완료된 주문의 부분 취소로 돌려받았으면 그 취소 건 id, 아니면 null (ADR 0024).
 *                   돌려받은 줄은 해제·확정·통째 반환에서 빠진다
 */
public record ReservationLine(ProductId productId, Quantity quantity, UUID returnedBy) {

    public ReservationLine {
        Objects.requireNonNull(productId, "productId");
        Objects.requireNonNull(quantity, "quantity");
    }

    public ReservationLine(ProductId productId, Quantity quantity) {
        this(productId, quantity, null);
    }

    public static ReservationLine of(UUID productId, int quantity) {
        return new ReservationLine(ProductId.of(productId), Quantity.of(quantity));
    }

    public boolean isReturned() {
        return returnedBy != null;
    }

    ReservationLine returnedBy(UUID cancellationId) {
        return new ReservationLine(productId, quantity, Objects.requireNonNull(cancellationId, "cancellationId"));
    }
}
