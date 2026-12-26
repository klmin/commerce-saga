package com.klmin.commerce.orderservice.review.domain;

import com.klmin.commerce.orderservice.common.error.DomainValidationException;

/** 상품 화면의 리뷰 순서. 같으면 최신순 */
public enum ReviewSort {
    LATEST,
    HELPFUL;

    public static ReviewSort parse(String value) {
        return switch (value) {
            case "latest" -> LATEST;
            case "helpful" -> HELPFUL;
            default -> throw new DomainValidationException("sort must be latest or helpful");
        };
    }
}
