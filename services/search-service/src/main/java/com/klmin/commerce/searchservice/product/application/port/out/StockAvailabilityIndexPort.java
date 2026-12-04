package com.klmin.commerce.searchservice.product.application.port.out;

import java.util.UUID;

/**
 * 검색 문서의 재고 필드 쓰기 (ADR 0025). 버전은 inventory 의 availability version: 저장된 것보다 크지 않으면 바꾸지 않는다.
 * 상품 필드는 건드리지 않고, 상품이 아직 색인되지 않았으면 재고 전용 문서를 만든다(검색에는 나오지 않음)
 */
public interface StockAvailabilityIndexPort {

    /** @return 반영했으면 true, 같은·옛 버전이라 건너뛰었으면 false */
    boolean saveAvailability(UUID productId, boolean inStock, long version);
}
