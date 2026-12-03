package com.klmin.commerce.inventoryservice.stock.application.port.in;

import com.klmin.commerce.inventoryservice.stock.domain.Stock;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

public interface GetStockUseCase {

    /** 한 번에 물을 수 있는 상품 수 (주문 최대 줄 수와 같다) */
    int MAX_IDS = 50;

    /** 재고 행이 없으면 가용 0 (ADR 0025) */
    Stock getStock(UUID productId);

    /**
     * 여러 상품의 재고 (order 의 주문 전 확인, ADR 0025). 요청한 순서대로, 중복은 한 번만, 재고 행이 없으면 가용 0.
     * 잠그지 않고 읽는다(최종 판정은 Saga 재고 예약)
     */
    List<Stock> getStocks(Collection<UUID> productIds);
}
