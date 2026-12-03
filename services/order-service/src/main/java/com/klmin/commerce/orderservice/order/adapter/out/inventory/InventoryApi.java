package com.klmin.commerce.orderservice.order.adapter.out.inventory;

import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.service.annotation.GetExchange;
import org.springframework.web.service.annotation.HttpExchange;

import java.util.List;
import java.util.UUID;

/**
 * inventory-service 재고 조회 {@code GET /stocks?ids=} (ADR 0025). 주소·타임아웃은 HTTP 서비스 그룹 {@code inventory}
 * 설정({@code spring.http.serviceclient.inventory.*}). Boot 가 구성한 RestClient 라 trace 문맥이 이어진다 (ADR 0013)
 */
@HttpExchange("/stocks")
interface InventoryApi {

    @GetExchange
    StocksResponse findByIds(@RequestParam("ids") String ids);

    record StocksResponse(List<Item> items) {
    }

    record Item(UUID productId, long available) {
    }
}
