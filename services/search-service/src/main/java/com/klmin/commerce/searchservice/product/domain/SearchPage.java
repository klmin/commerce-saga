package com.klmin.commerce.searchservice.product.domain;

import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * 검색 결과 한 페이지와 조건에 맞는 전체 수
 *
 * @param inStockIds 이 페이지에서 살 수 있는 상품 (ADR 0025). 재고 정보가 없는 상품은 품절이라 빠진다
 * @param nextCursor 다음 쪽을 읽을 cursor (ADR 0060). 마지막 쪽이면 null. 내용은 저장소 어댑터만 안다
 */
public record SearchPage(List<SearchableProduct> items, long total, Set<UUID> inStockIds, String nextCursor) {

    public SearchPage {
        items = List.copyOf(items);
        inStockIds = Set.copyOf(inStockIds);
    }

    public SearchPage(List<SearchableProduct> items, long total) {
        this(items, total, Set.of(), null);
    }

    public boolean inStock(UUID productId) {
        return inStockIds.contains(productId);
    }
}
