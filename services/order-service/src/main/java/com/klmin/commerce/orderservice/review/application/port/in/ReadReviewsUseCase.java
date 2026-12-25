package com.klmin.commerce.orderservice.review.application.port.in;

import java.util.List;
import java.util.Set;
import java.util.UUID;

/** 누구나 보는 평점과 리뷰 (ADR 0051) */
public interface ReadReviewsUseCase {

    int MAX_PRODUCTS = 50;

    /** 평가가 있는 상품만. {@link #MAX_PRODUCTS} 개까지 */
    List<RatingResult> ratings(Set<UUID> productIds);

    /** 평가가 없으면 0 */
    RatingResult rating(UUID productId);

    /** 글이 있는 리뷰, 최신순 */
    ReviewResult.Page reviews(UUID productId, ReviewPageQuery query);
}
