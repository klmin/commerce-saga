package com.klmin.commerce.notificationservice.restock.application.port.in;

import java.util.UUID;

/**
 * 재고 전환(inventory.events)을 반영하고, "살 수 있음"이 되면 ACTIVE 신청자에게 한 번 알린다 (ADR 0026).
 * 같은·옛 version 은 건너뛰므로 여러 번 불러도 결과가 같다
 */
public interface ApplyStockAvailabilityUseCase {

    /** @return 반영했으면 true, 같은·옛 version 이라 건너뛰었으면 false */
    boolean apply(UUID productId, boolean inStock, long version);
}
