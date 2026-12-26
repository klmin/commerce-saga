package com.klmin.commerce.orderservice.review.application.port.out;

import com.klmin.commerce.orderservice.review.domain.ProductRating;
import java.util.List;
import java.util.UUID;

/** 상품별 평점 합계 (ADR 0054) */
public interface ProductRatingPort {

    /** 마지막으로 알린 합계. 없으면 만든다. 트랜잭션이 끝날 때까지 그 상품을 잠근다 */
    ProductRating lock(UUID productId);

    /** 지금 리뷰로 센 합계. 이 트랜잭션이 바꾼 것과 이미 커밋된 것을 모두 본다 */
    ProductRating.Totals count(UUID productId);

    void save(ProductRating rating);

    /** 알린 합계가 지금 리뷰와 다른 상품 */
    List<UUID> findOutdated(int limit);
}
