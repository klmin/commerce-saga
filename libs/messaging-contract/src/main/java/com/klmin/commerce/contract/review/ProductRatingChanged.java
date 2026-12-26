package com.klmin.commerce.contract.review;

import java.time.Instant;
import java.util.UUID;

/**
 * 이벤트(review.events): 상품의 평점 합계가 바뀌었다 (ADR 0054). 메시지 키 = productId (상품 단위 순서).
 * 숨긴 리뷰는 세지 않는다. 바뀐 값이 아니라 바뀐 뒤의 전체 합계라, 받는 쪽은 마지막 것만 있으면 된다.
 * <p>
 * {@code version} 은 상품별로 합계가 바뀔 때마다 1씩 오르는 값이다(커밋 순서와 같다). 받는 쪽은 가진 값보다 큰 version 만 반영해
 * 늦게 온·중복된 이벤트를 거른다. 같은 version 이 다시 올 수 있다(다시 보내기 스크립트).
 *
 * @param ratings 평가 수 (별점만 남긴 것 포함). 모두 지워지면 0
 * @param ratingSum 별점의 합. 평균 = ratingSum / ratings
 * @param reviews 글이 있는 평가 수
 */
public record ProductRatingChanged(
        UUID productId, long ratings, long ratingSum, long reviews, long version, Instant occurredAt) {

    public static final String TYPE = "ProductRatingChanged";
}
