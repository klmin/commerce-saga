package com.klmin.commerce.orderservice.review.application.service;

import com.klmin.commerce.orderservice.review.application.OwnReviewException;
import com.klmin.commerce.orderservice.review.application.ReviewNotFoundException;
import com.klmin.commerce.orderservice.review.application.port.in.HelpfulUseCase;
import com.klmin.commerce.orderservice.review.application.port.out.HelpfulPort;
import java.time.Clock;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class HelpfulService implements HelpfulUseCase {

    private final HelpfulPort helpfuls;
    private final Clock clock;

    HelpfulService(HelpfulPort helpfuls, Clock clock) {
        this.helpfuls = helpfuls;
        this.clock = clock;
    }

    @Override
    @Transactional
    public void mark(UUID userId, UUID reviewId) {
        UUID author = helpfuls.lockVisibleAuthor(reviewId).orElseThrow(() -> new ReviewNotFoundException(reviewId));
        if (author.equals(userId)) {
            throw new OwnReviewException();
        }
        helpfuls.insert(reviewId, userId, clock.instant());
    }

    @Override
    @Transactional
    public void unmark(UUID userId, UUID reviewId) {
        helpfuls.delete(reviewId, userId);
    }

    @Override
    @Transactional(readOnly = true)
    public List<UUID> marked(UUID userId, UUID productId) {
        return helpfuls.findReviewIds(userId, productId);
    }
}
