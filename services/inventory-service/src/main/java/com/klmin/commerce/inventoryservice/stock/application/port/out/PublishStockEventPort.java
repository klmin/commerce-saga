package com.klmin.commerce.inventoryservice.stock.application.port.out;

import com.klmin.commerce.inventoryservice.stock.domain.AvailabilityChange;

import java.time.Instant;

/** 재고 이벤트 발행 (inventory.events, outbox). 재고 변경과 같은 트랜잭션에서 부른다 (ADR 0025) */
public interface PublishStockEventPort {

    void availabilityChanged(AvailabilityChange change, Instant occurredAt);
}
