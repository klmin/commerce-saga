package com.klmin.commerce.orderservice.review.application;

import com.klmin.commerce.orderservice.common.error.ConflictException;
import java.util.Map;

public class ReviewHiddenException extends ConflictException {

    public ReviewHiddenException() {
        super("관리자가 숨긴 리뷰는 바꾸거나 지울 수 없습니다.");
    }

    @Override
    public Map<String, Object> properties() {
        return Map.of();
    }
}
