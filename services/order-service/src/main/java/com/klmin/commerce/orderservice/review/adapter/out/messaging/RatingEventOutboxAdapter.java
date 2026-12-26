package com.klmin.commerce.orderservice.review.adapter.out.messaging;

import com.klmin.commerce.contract.Topics;
import com.klmin.commerce.contract.review.ProductRatingChanged;
import com.klmin.commerce.orderservice.review.application.port.out.PublishRatingEventPort;
import com.klmin.commerce.orderservice.review.domain.ProductRating;
import com.klmin.commerce.outbox.OutboxWriter;
import java.time.Instant;
import org.springframework.stereotype.Component;

/** 평점 이벤트를 outbox 에 저장한다. 메시지 키 = 상품 id (ADR 0054) */
@Component
class RatingEventOutboxAdapter implements PublishRatingEventPort {

    private final OutboxWriter outbox;

    RatingEventOutboxAdapter(OutboxWriter outbox) {
        this.outbox = outbox;
    }

    @Override
    public void ratingChanged(ProductRating rating, Instant occurredAt) {
        ProductRating.Totals totals = rating.totals();
        outbox.append(
                Topics.REVIEW_EVENTS,
                rating.productId().toString(),
                ProductRatingChanged.TYPE,
                new ProductRatingChanged(
                        rating.productId(),
                        totals.ratings(),
                        totals.ratingSum(),
                        totals.reviews(),
                        rating.version(),
                        occurredAt));
    }
}
