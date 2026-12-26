package com.klmin.commerce.orderservice.review.application;

import com.klmin.commerce.orderservice.common.error.UnprocessableRequestException;

public class OwnReviewException extends UnprocessableRequestException {

    public OwnReviewException() {
        super("내가 쓴 리뷰에는 도움돼요를 누를 수 없습니다.");
    }
}
