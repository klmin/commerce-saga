package com.klmin.commerce.orderservice.order.adapter.out.product;

import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.service.annotation.GetExchange;
import org.springframework.web.service.annotation.HttpExchange;

import java.util.List;
import java.util.UUID;

/**
 * product-service 공개 조회 (ADR 0016). HTTP Interface 로 선언하고, 주소·타임아웃은 HTTP 서비스 그룹 {@code product}
 * 설정({@code spring.http.serviceclient.product.*})에서 받는다. 아래에서 도는 것은 Boot 가 구성한 RestClient 라
 * trace 문맥(traceparent)이 product 로 이어진다 (ADR 0013).
 */
@HttpExchange("/products")
interface ProductApi {

    @GetExchange
    ProductsResponse findByIds(@RequestParam("ids") String ids);

    record ProductsResponse(List<Item> items) {
    }

    record Item(UUID id, String name, long price, boolean onSale) {
    }
}
