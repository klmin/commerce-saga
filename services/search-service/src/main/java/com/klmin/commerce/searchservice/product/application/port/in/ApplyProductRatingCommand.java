package com.klmin.commerce.searchservice.product.application.port.in;

import java.util.UUID;

/**
 * 상품 평점 합계 변경 (review.events, ADR 0054)
 *
 * @param ratings   리뷰 수 (별점만 남긴 것 포함)
 * @param ratingSum 별점의 합
 * @param version   order-service 가 상품별로 합계가 바뀔 때마다 1씩 올리는 값
 */
public record ApplyProductRatingCommand(UUID productId, long ratings, long ratingSum, long version) {}
