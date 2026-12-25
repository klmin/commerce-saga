package com.klmin.commerce.productservice.product.domain;

import com.klmin.commerce.productservice.common.error.DomainValidationException;

/** 상세 정보의 글자 검사. 앞뒤 공백을 다듬고 줄바꿈은 \n 하나로 맞춘다 */
final class DetailText {

    private DetailText() {}

    static String optional(String field, String text, int maxLength) {
        String value = text == null ? "" : text.replace("\r\n", "\n").strip();
        if (value.length() > maxLength) {
            throw new DomainValidationException(field + " must be at most " + maxLength + " characters");
        }
        // PostgreSQL 은 글자 NUL 을 저장하지 못한다
        if (value.indexOf('\0') >= 0) {
            throw new DomainValidationException(field + " must not contain NUL");
        }
        return value;
    }

    static String required(String field, String text, int maxLength) {
        String value = optional(field, text, maxLength);
        if (value.isEmpty()) {
            throw new DomainValidationException(field + " must not be blank");
        }
        return value;
    }
}
