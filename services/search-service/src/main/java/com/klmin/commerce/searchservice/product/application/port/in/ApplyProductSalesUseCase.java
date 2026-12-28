package com.klmin.commerce.searchservice.product.application.port.in;

import java.util.UUID;

/** 상품의 최근 판매 수량을 검색 색인에 반영한다 (ADR 0064) */
public interface ApplyProductSalesUseCase {

    /** @return 반영했으면 true, 같거나 옛 version 이라 건너뛰었으면 false */
    boolean apply(UUID productId, long quantity, long version);
}
