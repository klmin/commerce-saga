package com.klmin.commerce.searchservice.product.domain;

import com.klmin.commerce.searchservice.common.error.DomainValidationException;
import java.util.regex.Pattern;

/**
 * 상품 검색 조건.
 *
 * @param keyword    이름·카테고리 검색어 (없으면 전체). 앞뒤 공백 제거, 최대 {@value #MAX_KEYWORD_LENGTH}자
 * @param minPrice   최소 가격 (없으면 null)
 * @param maxPrice   최대 가격 (없으면 null)
 * @param onSaleOnly 판매 중인 상품만
 * @param sort       정렬
 * @param page       0부터
 * @param size       1~{@value #MAX_SIZE}. 앞에서부터 {@value #MAX_WINDOW}건까지만 넘겨 볼 수 있다
 * @param category   카테고리 코드 (없으면 전체, ADR 0021). 없는 코드면 결과가 비어 있다
 * @param inStockOnly 살 수 있는 상품만 (ADR 0025). 재고 정보가 없는 상품은 품절로 본다
 * @param cursor     앞 쪽 결과의 {@link SearchPage#nextCursor()} (첫 쪽이면 null, ADR 0060). page 와 함께 쓰지 않는다.
 *                   깊이 제한이 없고, 넘기는 사이 앞쪽 상품이 빠지거나 끼어도 밀리지 않는다
 */
public record SearchCriteria(
        String keyword,
        Long minPrice,
        Long maxPrice,
        boolean onSaleOnly,
        SearchSort sort,
        int page,
        int size,
        String category,
        boolean inStockOnly,
        String cursor) {

    public SearchCriteria(
            String keyword,
            Long minPrice,
            Long maxPrice,
            boolean onSaleOnly,
            SearchSort sort,
            int page,
            int size,
            String category,
            boolean inStockOnly) {
        this(keyword, minPrice, maxPrice, onSaleOnly, sort, page, size, category, inStockOnly, null);
    }

    public SearchCriteria(
            String keyword,
            Long minPrice,
            Long maxPrice,
            boolean onSaleOnly,
            SearchSort sort,
            int page,
            int size,
            String category) {
        this(keyword, minPrice, maxPrice, onSaleOnly, sort, page, size, category, false);
    }

    public static final int MAX_KEYWORD_LENGTH = 100;
    public static final int MAX_SIZE = 100;
    /** Elasticsearch 기본 max_result_window */
    public static final int MAX_WINDOW = 10_000;

    private static final Pattern CATEGORY = Pattern.compile("[a-z][a-z0-9-]{0,29}");

    public SearchCriteria {
        keyword = keyword == null || keyword.isBlank() ? null : keyword.trim();
        if (keyword != null && keyword.length() > MAX_KEYWORD_LENGTH) {
            throw new DomainValidationException("검색어는 " + MAX_KEYWORD_LENGTH + "자 이하여야 합니다");
        }
        if (minPrice != null && minPrice < 0 || maxPrice != null && maxPrice < 0) {
            throw new DomainValidationException("가격 범위는 0 이상이어야 합니다");
        }
        if (minPrice != null && maxPrice != null && minPrice > maxPrice) {
            throw new DomainValidationException("최소 가격이 최대 가격보다 큽니다");
        }
        if (sort == null) {
            sort = SearchSort.RELEVANCE;
        }
        if (page < 0 || page >= MAX_WINDOW) {
            throw new DomainValidationException("page 는 0 이상 " + MAX_WINDOW + " 미만이어야 합니다");
        }
        if (size < 1 || size > MAX_SIZE) {
            throw new DomainValidationException("size 는 1~" + MAX_SIZE + " 이어야 합니다");
        }
        // long 으로 먼저 바꿔 큰 page(예: int 최댓값)가 넘쳐 검사를 통과하지 않게
        if (((long) page + 1) * size > MAX_WINDOW) {
            throw new DomainValidationException("앞에서부터 " + MAX_WINDOW + "건까지만 볼 수 있습니다. 검색어를 좁혀 주세요");
        }
        cursor = cursor == null || cursor.isBlank() ? null : cursor.trim();
        if (cursor != null && page > 0) {
            throw new DomainValidationException("cursor 와 page 는 함께 쓸 수 없습니다");
        }
        category = category == null || category.isBlank() ? null : category.trim();
        if (category != null && !CATEGORY.matcher(category).matches()) {
            throw new DomainValidationException("카테고리 코드 형식이 아닙니다");
        }
    }

    public SearchCriteria(
            String keyword, Long minPrice, Long maxPrice, boolean onSaleOnly, SearchSort sort, int page, int size) {
        this(keyword, minPrice, maxPrice, onSaleOnly, sort, page, size, null);
    }

    /** 위 검사로 {@value #MAX_WINDOW} 이하라 int 에 들어간다 */
    public int from() {
        return Math.toIntExact((long) page * size);
    }
}
