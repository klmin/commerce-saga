package com.klmin.commerce.orderservice.review.application;

import com.klmin.commerce.orderservice.common.error.UnprocessableRequestException;

public class NotPurchasedException extends UnprocessableRequestException {

    public NotPurchasedException() {
        super("이 상품을 산 회원만 평가할 수 있습니다.");
    }
}
