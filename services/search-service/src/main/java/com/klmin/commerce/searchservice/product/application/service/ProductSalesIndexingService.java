package com.klmin.commerce.searchservice.product.application.service;

import com.klmin.commerce.searchservice.product.application.port.in.ApplyProductSalesUseCase;
import com.klmin.commerce.searchservice.product.application.port.out.ProductSalesIndexPort;
import java.util.UUID;
import org.springframework.stereotype.Service;

/** 최근 판매 수량 → 검색 색인 (ADR 0064). 멱등·순서는 색인이 version 으로 지킨다 */
@Service
class ProductSalesIndexingService implements ApplyProductSalesUseCase {

    private final ProductSalesIndexPort indexPort;

    ProductSalesIndexingService(ProductSalesIndexPort indexPort) {
        this.indexPort = indexPort;
    }

    @Override
    public boolean apply(UUID productId, long quantity, long version) {
        return indexPort.saveSales(productId, quantity, version);
    }
}
