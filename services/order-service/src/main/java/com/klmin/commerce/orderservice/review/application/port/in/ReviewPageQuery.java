package com.klmin.commerce.orderservice.review.application.port.in;

import com.klmin.commerce.orderservice.common.error.DomainValidationException;

public record ReviewPageQuery(int page, int size) {

    public ReviewPageQuery {
        if (page < 0 || page > 10_000) {
            throw new DomainValidationException("page must be between 0 and 10000");
        }
        if (size < 1 || size > 50) {
            throw new DomainValidationException("size must be between 1 and 50");
        }
    }
}
