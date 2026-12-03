package com.klmin.commerce.orderservice.order.application;

import com.klmin.commerce.orderservice.common.error.ConflictException;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 주문 전 확인에서 가용 재고가 주문 수량보다 적음 (409, ADR 0025). 주문은 만들지 않았고 Idempotency-Key 도 남기지 않았다.
 * 응답에 모자란 상품과 지금 가용 수량을 실어 화면이 안내하게 한다
 */
public class OutOfStockException extends ConflictException {

    private final List<Shortage> insufficientStock;

    public OutOfStockException(List<Shortage> insufficientStock) {
        super("재고가 모자란 상품이 있습니다. 수량을 줄이거나 그 상품을 빼고 다시 주문해 주세요.");
        this.insufficientStock = List.copyOf(insufficientStock);
    }

    public List<Shortage> insufficientStock() {
        return insufficientStock;
    }

    @Override
    public Map<String, Object> properties() {
        return Map.of("insufficientStock", insufficientStock);
    }

    /** @param available 확인한 순간의 가용 재고 (몇 초 뒤 달라질 수 있다) */
    public record Shortage(UUID productId, long requested, long available) {
    }
}
