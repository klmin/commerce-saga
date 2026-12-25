package com.klmin.commerce.orderservice.review.application;

import com.klmin.commerce.orderservice.common.error.NotFoundException;
import java.util.UUID;

public class ReviewNotFoundException extends NotFoundException {

    public ReviewNotFoundException(UUID reviewId) {
        super("리뷰가 없습니다: " + reviewId);
    }
}
