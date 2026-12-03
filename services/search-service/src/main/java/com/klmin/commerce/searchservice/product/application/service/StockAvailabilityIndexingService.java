package com.klmin.commerce.searchservice.product.application.service;

import com.klmin.commerce.searchservice.common.error.DomainValidationException;
import com.klmin.commerce.searchservice.product.application.port.in.ApplyStockAvailabilityCommand;
import com.klmin.commerce.searchservice.product.application.port.in.ApplyStockAvailabilityUseCase;
import com.klmin.commerce.searchservice.product.application.port.out.StockAvailabilityIndexPort;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * 재고 전환 → 검색 색인 (ADR 0025). 멱등·순서는 문서의 stock_version 이 맡는다(search 는 DB 가 없다, ADR 0010).
 * 상품 CDC 와 같은 문서를 쓰지만 서로의 필드·버전은 건드리지 않는다
 */
@Service
class StockAvailabilityIndexingService implements ApplyStockAvailabilityUseCase {

    private static final Logger log = LoggerFactory.getLogger(StockAvailabilityIndexingService.class);

    private final StockAvailabilityIndexPort indexPort;

    StockAvailabilityIndexingService(StockAvailabilityIndexPort indexPort) {
        this.indexPort = indexPort;
    }

    @Override
    public boolean apply(ApplyStockAvailabilityCommand command) {
        if (command.productId() == null) {
            throw new DomainValidationException("상품 id 가 없습니다");
        }
        if (command.version() < 1) {
            throw new DomainValidationException("재고 버전은 1 이상이어야 합니다 (productId=" + command.productId() + ")");
        }
        boolean saved = indexPort.saveAvailability(command.productId(), command.inStock(), command.version());
        if (!saved) {
            log.info("같은·옛 재고 버전이라 건너뜀 (productId={}, version={})", command.productId(), command.version());
        }
        return saved;
    }
}
