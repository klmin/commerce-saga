package com.klmin.commerce.orderservice.review.application.port.in;

import com.klmin.commerce.orderservice.common.error.DomainValidationException;
import com.klmin.commerce.orderservice.review.domain.ReviewCursor;

/** @param after 이 리뷰 다음부터 (최신순만, ADR 0061). 첫 쪽이거나 page 로 읽으면 null */
public record ReviewPageQuery(int page, int size, ReviewCursor after) {

    public ReviewPageQuery(int page, int size) {
        this(page, size, null);
    }

    public ReviewPageQuery {
        if (page < 0 || page > 10_000) {
            throw new DomainValidationException("page must be between 0 and 10000");
        }
        if (size < 1 || size > 50) {
            throw new DomainValidationException("size must be between 1 and 50");
        }
        if (after != null && page > 0) {
            throw new DomainValidationException("cursor and page cannot be used together");
        }
    }
}
