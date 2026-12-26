package com.klmin.commerce.orderservice.review.application.service;

import com.klmin.commerce.orderservice.review.application.port.out.ProductRatingPort;
import com.klmin.commerce.orderservice.review.application.port.out.PublishRatingEventPort;
import com.klmin.commerce.orderservice.review.domain.ProductRating;
import java.time.Clock;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * 상품의 평점 합계가 달라졌으면 version 을 올리고 outbox 에 쓴다 (ADR 0054).
 * 상품을 잠근 뒤에 세므로, 나중 version 은 앞 version 이 본 리뷰를 모두 본다. 리뷰를 바꾼 뒤에 부른다
 */
@Component
class RatingPublisher {

    private final ProductRatingPort ratings;
    private final PublishRatingEventPort events;
    private final Clock clock;

    RatingPublisher(ProductRatingPort ratings, PublishRatingEventPort events, Clock clock) {
        this.ratings = ratings;
        this.events = events;
        this.clock = clock;
    }

    /** @return 알렸으면 true, 합계가 그대로면 false */
    @Transactional(propagation = Propagation.MANDATORY)
    public boolean publishIfChanged(UUID productId) {
        ProductRating announced = ratings.lock(productId);
        Optional<ProductRating> changed = announced.changedTo(ratings.count(productId));
        changed.ifPresent(rating -> {
            ratings.save(rating);
            events.ratingChanged(rating, clock.instant());
        });
        return changed.isPresent();
    }
}
