package com.klmin.commerce.orderservice.review.application;

import com.klmin.commerce.orderservice.common.error.UnprocessableRequestException;

public class ReplyNotAllowedException extends UnprocessableRequestException {

    public ReplyNotAllowedException() {
        super("글이 없는 평가에는 답글을 달 수 없습니다.");
    }
}
