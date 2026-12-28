package com.klmin.commerce.searchservice.product.application.port.out;

import java.util.UUID;

/** 상품 문서의 최근 판매 수량 (ADR 0064) */
public interface ProductSalesIndexPort {

    /** 저장된 version 보다 클 때만 반영한다. 상품보다 먼저 와도 된다 */
    boolean saveSales(UUID productId, long quantity, long version);
}
