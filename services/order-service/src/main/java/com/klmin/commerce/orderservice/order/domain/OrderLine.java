package com.klmin.commerce.orderservice.order.domain;

import com.klmin.commerce.orderservice.common.error.DomainValidationException;

import java.util.Objects;
import java.util.UUID;

/**
 * 주문 항목 (Order 애그리거트 내부의 값 객체).
 * 단가는 1단계에서 요청 값으로 받는다. 상품 서비스(5단계)가 생기면 그 가격으로 바꾼다.
 * <p>
 * 단가·수량·항목 수 상한이 있어 주문 합계가 long 범위를 넘지 않는다 (최대 50 x 1,000 x 1억).
 * <p>
 * 완료 후 부분 취소(ADR 0024)는 줄 통째로 한다. 취소된 줄은 그 취소 건 id({@code cancellationId})를 가진다 (취소 전이면 null).
 */
public record OrderLine(ProductId productId, Quantity quantity, Money unitPrice, UUID cancellationId) {

    public static final int MAX_QUANTITY = 1_000;
    public static final long MAX_UNIT_PRICE = 100_000_000L;

    public OrderLine {
        Objects.requireNonNull(productId, "productId");
        Objects.requireNonNull(quantity, "quantity");
        Objects.requireNonNull(unitPrice, "unitPrice");
        if (quantity.value() > MAX_QUANTITY) {
            throw new DomainValidationException("quantity must be between 1 and " + MAX_QUANTITY);
        }
        if (unitPrice.value() > MAX_UNIT_PRICE) {
            throw new DomainValidationException("unitPrice must be between 0 and " + MAX_UNIT_PRICE);
        }
    }

    /** 취소되지 않은 줄 */
    public OrderLine(ProductId productId, Quantity quantity, Money unitPrice) {
        this(productId, quantity, unitPrice, null);
    }

    /** 원시 값에서 만든다 (요청·저장소 매핑용). 각 값의 규칙 위반은 DomainValidationException */
    public static OrderLine of(UUID productId, int quantity, long unitPrice) {
        return of(productId, quantity, unitPrice, null);
    }

    /** 저장소 매핑용. cancellationId 는 이 줄을 취소한 취소 건 (없으면 null) */
    public static OrderLine of(UUID productId, int quantity, long unitPrice, UUID cancellationId) {
        return new OrderLine(ProductId.of(productId), Quantity.of(quantity), Money.of(unitPrice), cancellationId);
    }

    public Money amount() {
        return unitPrice.times(quantity);
    }

    /** 부분 취소(ADR 0024)로 취소된 줄 */
    public boolean isCancelled() {
        return cancellationId != null;
    }

    OrderLine cancelledBy(UUID cancellationId) {
        return new OrderLine(productId, quantity, unitPrice, Objects.requireNonNull(cancellationId, "cancellationId"));
    }
}
