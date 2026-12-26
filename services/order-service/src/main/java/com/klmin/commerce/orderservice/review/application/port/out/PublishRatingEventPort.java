package com.klmin.commerce.orderservice.review.application.port.out;

import com.klmin.commerce.orderservice.review.domain.ProductRating;
import java.time.Instant;

/** 평점 이벤트 발행 (review.events, outbox). 리뷰 변경과 같은 트랜잭션에서 부른다 (ADR 0054) */
public interface PublishRatingEventPort {

    void ratingChanged(ProductRating rating, Instant occurredAt);
}
