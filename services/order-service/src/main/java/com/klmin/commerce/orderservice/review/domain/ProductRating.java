package com.klmin.commerce.orderservice.review.domain;

import java.util.Optional;
import java.util.UUID;

/**
 * 알린 상품 평점 합계 (ADR 0054)
 *
 * @param version 합계가 바뀔 때마다 1씩 오른다. 0 이면 아직 알린 적이 없다
 */
public record ProductRating(UUID productId, Totals totals, long version) {

    /** @param ratings 평가 수. @param ratingSum 별점의 합. @param reviews 글이 있는 평가 수 */
    public record Totals(long ratings, long ratingSum, long reviews) {}

    /** 합계가 달라졌으면 다음 version, 같으면 빈 값 */
    public Optional<ProductRating> changedTo(Totals now) {
        return now.equals(totals) ? Optional.empty() : Optional.of(new ProductRating(productId, now, version + 1));
    }
}
