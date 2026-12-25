package com.klmin.commerce.orderservice.review.application.port.in;

import java.util.List;
import java.util.UUID;

/**
 * 상품 하나의 평점. 숨긴 리뷰는 세지 않는다
 *
 * @param counts 1점부터 5점까지의 평가 수
 * @param reviews 글이 있는 평가 수
 */
public record RatingResult(UUID productId, List<Long> counts, long reviews) {

    public static RatingResult none(UUID productId) {
        return new RatingResult(productId, List.of(0L, 0L, 0L, 0L, 0L), 0);
    }

    public long ratings() {
        return counts.stream().mapToLong(Long::longValue).sum();
    }

    /** 평가가 없으면 0 */
    public double average() {
        long sum = 0;
        for (int i = 0; i < counts.size(); i++) {
            sum += counts.get(i) * (i + 1);
        }
        return ratings() == 0 ? 0 : (double) sum / ratings();
    }
}
