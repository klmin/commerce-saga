package com.klmin.commerce.orderservice.review.domain;

import com.klmin.commerce.orderservice.common.error.DomainValidationException;

/** 리뷰와 답글에 함께 쓰는 글 규칙 */
final class ReviewText {

    static final int MAX_LENGTH = 1_000;

    private ReviewText() {}

    /** 앞뒤 공백을 뺀 글. 없으면 빈 글 */
    static String clean(String text) {
        String body = text == null ? "" : text.strip();
        if (body.length() > MAX_LENGTH) {
            throw new DomainValidationException("글은 1,000자까지 쓸 수 있습니다.");
        }
        if (body.indexOf('\0') >= 0) {
            throw new DomainValidationException("쓸 수 없는 글자가 있습니다.");
        }
        return body;
    }
}
