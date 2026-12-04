package com.klmin.commerce.inventoryservice.stock.application.port.in;

/**
 * 한 번도 알리지 않았는데 가용이 있는 재고(availability version 0)를 "살 수 있음" version 1 로 알린다 (ADR 0025).
 * V10 이전부터 있던 행(시드 등)이 대상이다. 그 뒤의 행은 0 에서 올라갈 때 전환으로 알린다
 */
public interface AnnounceInitialAvailabilityUseCase {

    /** @return 이번에 알린 상품 수 */
    int announceBatch();
}
