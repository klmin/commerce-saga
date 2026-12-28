package com.klmin.commerce.searchservice.product.adapter.in.web;

import com.klmin.commerce.searchservice.product.application.port.in.ProductSearchResult;
import com.klmin.commerce.searchservice.product.application.port.in.SearchProductsQuery;
import com.klmin.commerce.searchservice.product.application.port.in.SearchProductsUseCase;
import java.util.List;
import java.util.UUID;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 상품 검색 (공개, Gateway {@code GET /api/search/products}). 결과 가격은 안내용이다: 주문 때 order-service 가
 * product-service 의 지금 가격으로 다시 확인한다 (ADR 0016). 검색 저장소 장애면 503
 */
@RestController
@RequestMapping("/search")
class SearchController {

    private final SearchProductsUseCase searchProductsUseCase;

    SearchController(SearchProductsUseCase searchProductsUseCase) {
        this.searchProductsUseCase = searchProductsUseCase;
    }

    @GetMapping("/products")
    SearchResponse searchProducts(
            @RequestParam(required = false) String q,
            @RequestParam(required = false) Long minPrice,
            @RequestParam(required = false) Long maxPrice,
            @RequestParam(defaultValue = "true") boolean onSaleOnly,
            // 정렬은 그대로다: 품절 상품을 뒤로 보내지 않는다 (ADR 0025)
            @RequestParam(required = false) String sort,
            @RequestParam(required = false) String category,
            @RequestParam(defaultValue = "false") boolean inStockOnly,
            // 이어 읽기 (ADR 0060). page 는 번호로 바로 가는 조회용이고 앞 10,000건까지
            @RequestParam(required = false) String cursor,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        ProductSearchResult result = searchProductsUseCase.search(new SearchProductsQuery(
                q, minPrice, maxPrice, onSaleOnly, sort, page, size, category, inStockOnly, cursor));
        return new SearchResponse(
                result.items().stream()
                        .map(i -> new SearchResponse.Item(
                                i.id(),
                                i.name(),
                                i.description(),
                                i.price(),
                                i.onSale(),
                                i.category(),
                                i.imagePath(),
                                i.inStock()))
                        .toList(),
                result.total(),
                result.page(),
                result.size(),
                result.nextCursor());
    }

    /** nextCursor: 다음 쪽 요청의 cursor. 마지막 쪽이면 null */
    record SearchResponse(List<Item> items, long total, int page, int size, String nextCursor) {

        /**
         * imagePath: 화면이 {@code /api} 를 붙여 읽는다(product-service 이미지 API, ADR 0021). 없으면 null.
         * inStock: 살 수 있는가(ADR 0025). 몇 초 늦을 수 있어 상세·주문 폼은 inventory 에서 바로 읽는다
         */
        record Item(
                UUID id,
                String name,
                String description,
                long price,
                boolean onSale,
                String category,
                String imagePath,
                boolean inStock) {}
    }
}
