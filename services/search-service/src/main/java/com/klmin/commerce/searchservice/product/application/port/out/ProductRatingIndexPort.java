package com.klmin.commerce.searchservice.product.application.port.out;

import java.util.UUID;

/**
 * 검색 문서의 평점 필드 쓰기 (ADR 0054). 저장된 version 보다 크지 않으면 바꾸지 않는다. 상품·재고 필드는 건드리지 않고,
 * 상품이 아직 색인되지 않았으면 평점만 가진 문서를 만든다(검색에는 나오지 않음)
 */
public interface ProductRatingIndexPort {

    /**
     * @param average 별점의 평균. 리뷰가 없으면 null
     * @param count   리뷰 수 (별점만 남긴 것 포함)
     * @return 반영했으면 true, 같은·옛 버전이라 건너뛰었으면 false
     */
    boolean saveRating(UUID productId, Double average, long count, long version);
}
