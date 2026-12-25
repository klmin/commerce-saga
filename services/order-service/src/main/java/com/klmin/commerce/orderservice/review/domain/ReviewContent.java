package com.klmin.commerce.orderservice.review.domain;

import com.klmin.commerce.orderservice.common.error.DomainValidationException;

/**
 * 별점 1~5 와 글. 글이 비면 별점만 남긴 평가다
 *
 * @param body 앞뒤 공백을 뺀 글, 1,000자까지
 */
public record ReviewContent(int rating, String body) {

    public static final int MAX_RATING = 5;
    public static final int MAX_BODY_LENGTH = 1_000;

    public ReviewContent {
        if (rating < 1 || rating > MAX_RATING) {
            throw new DomainValidationException("별점은 1점부터 " + MAX_RATING + "점까지입니다.");
        }
        body = body == null ? "" : body.strip();
        if (body.length() > MAX_BODY_LENGTH) {
            throw new DomainValidationException("리뷰는 1,000자까지 쓸 수 있습니다.");
        }
        if (body.indexOf('\0') >= 0) {
            throw new DomainValidationException("쓸 수 없는 글자가 있습니다.");
        }
    }
}
