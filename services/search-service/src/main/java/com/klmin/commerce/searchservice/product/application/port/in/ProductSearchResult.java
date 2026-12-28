package com.klmin.commerce.searchservice.product.application.port.in;

import java.util.List;
import java.util.UUID;

/** @param nextCursor 다음 쪽을 읽을 cursor (ADR 0060). 마지막 쪽이면 null */
public record ProductSearchResult(List<Item> items, long total, int page, int size, String nextCursor) {

    public ProductSearchResult(List<Item> items, long total, int page, int size) {
        this(items, total, page, size, null);
    }

    /**
     * @param category  카테고리 코드 (색인에 없으면 null)
     * @param imagePath 대표 이미지 읽기 경로(product-service 기준, 화면이 {@code /api} 를 붙인다). 없으면 null
     * @param inStock   살 수 있는가 (ADR 0025). 재고 정보가 없으면 false(품절). 몇 초 늦을 수 있어 주문 직전에는 다시 본다
     */
    public record Item(
            UUID id,
            String name,
            String description,
            long price,
            boolean onSale,
            String category,
            String imagePath,
            boolean inStock) {

        public Item(
                UUID id,
                String name,
                String description,
                long price,
                boolean onSale,
                String category,
                String imagePath) {
            this(id, name, description, price, onSale, category, imagePath, false);
        }

        public Item(UUID id, String name, String description, long price, boolean onSale) {
            this(id, name, description, price, onSale, null, null, false);
        }
    }
}
