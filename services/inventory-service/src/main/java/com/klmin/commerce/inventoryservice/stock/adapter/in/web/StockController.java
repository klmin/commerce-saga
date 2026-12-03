package com.klmin.commerce.inventoryservice.stock.adapter.in.web;

import com.klmin.commerce.inventoryservice.stock.application.port.in.GetStockUseCase;
import com.klmin.commerce.inventoryservice.stock.domain.Stock;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

/** 재고 조회 (상품 화면·시연용, 로그인 없이). 입고·차감은 AdminStockController (ADR 0019) */
@RestController
@RequestMapping("/stocks")
class StockController {

    private final GetStockUseCase getStockUseCase;

    StockController(GetStockUseCase getStockUseCase) {
        this.getStockUseCase = getStockUseCase;
    }

    @GetMapping("/{productId}")
    StockResponse getStock(@PathVariable UUID productId) {
        return StockResponse.of(getStockUseCase.getStock(productId));
    }

    /**
     * 여러 상품의 재고 {@code GET /stocks?ids=a,b} (order 의 주문 전 확인, ADR 0025). 재고 행이 없으면 가용 0.
     * 1~{@value GetStockUseCase#MAX_IDS}개, 넘거나 비면 400
     */
    @GetMapping(params = "ids")
    StocksResponse getStocks(@RequestParam List<UUID> ids) {
        return new StocksResponse(getStockUseCase.getStocks(ids).stream().map(StockResponse::of).toList());
    }

    record StockResponse(UUID productId, long available, long reserved) {

        static StockResponse of(Stock stock) {
            return new StockResponse(stock.productId().value(), stock.available(), stock.reserved());
        }
    }

    record StocksResponse(List<StockResponse> items) {
    }
}
