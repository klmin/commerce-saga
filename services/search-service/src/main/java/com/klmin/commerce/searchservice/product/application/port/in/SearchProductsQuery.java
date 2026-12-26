package com.klmin.commerce.searchservice.product.application.port.in;

/**
 * @param sort        relevance(기본), price-asc, price-desc, newest, rating, reviews
 * @param category    카테고리 코드 (없으면 전체, ADR 0021)
 * @param inStockOnly 살 수 있는 상품만 (ADR 0025). 재고 정보가 없는 상품은 품절로 본다
 */
public record SearchProductsQuery(
        String keyword,
        Long minPrice,
        Long maxPrice,
        boolean onSaleOnly,
        String sort,
        int page,
        int size,
        String category,
        boolean inStockOnly) {

    public SearchProductsQuery(
            String keyword,
            Long minPrice,
            Long maxPrice,
            boolean onSaleOnly,
            String sort,
            int page,
            int size,
            String category) {
        this(keyword, minPrice, maxPrice, onSaleOnly, sort, page, size, category, false);
    }

    public SearchProductsQuery(
            String keyword, Long minPrice, Long maxPrice, boolean onSaleOnly, String sort, int page, int size) {
        this(keyword, minPrice, maxPrice, onSaleOnly, sort, page, size, null, false);
    }
}
