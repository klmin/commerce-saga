package com.klmin.commerce.orderservice.review.domain;

import com.klmin.commerce.orderservice.common.error.DomainValidationException;

/**
 * 판매자 답글 (ADR 0053)
 *
 * @param body 앞뒤 공백을 뺀 글, 1자부터 1,000자까지
 */
public record ReviewReply(String body) {

    public ReviewReply {
        body = ReviewText.clean(body);
        if (body.isEmpty()) {
            throw new DomainValidationException("답글을 써 주세요.");
        }
    }
}
