package com.klmin.commerce.orderservice.review.application.service;

import com.github.f4b6a3.uuid.UuidCreator;
import com.klmin.commerce.orderservice.common.error.DomainValidationException;
import com.klmin.commerce.orderservice.order.application.port.in.CheckPurchaseUseCase;
import com.klmin.commerce.orderservice.review.application.NotPurchasedException;
import com.klmin.commerce.orderservice.review.application.ReplyNotAllowedException;
import com.klmin.commerce.orderservice.review.application.ReviewHiddenException;
import com.klmin.commerce.orderservice.review.application.ReviewNotFoundException;
import com.klmin.commerce.orderservice.review.application.port.in.ModerateReviewsUseCase;
import com.klmin.commerce.orderservice.review.application.port.in.MyReviewUseCase;
import com.klmin.commerce.orderservice.review.application.port.in.RatingResult;
import com.klmin.commerce.orderservice.review.application.port.in.ReadReviewsUseCase;
import com.klmin.commerce.orderservice.review.application.port.in.ReviewPageQuery;
import com.klmin.commerce.orderservice.review.application.port.in.ReviewResult;
import com.klmin.commerce.orderservice.review.application.port.out.ReviewPort;
import com.klmin.commerce.orderservice.review.domain.ReviewContent;
import com.klmin.commerce.orderservice.review.domain.ReviewCursor;
import com.klmin.commerce.orderservice.review.domain.ReviewReply;
import com.klmin.commerce.orderservice.review.domain.ReviewSort;
import java.time.Clock;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.BiFunction;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class ReviewService implements ReadReviewsUseCase, MyReviewUseCase, ModerateReviewsUseCase {

    private final ReviewPort reviews;
    private final CheckPurchaseUseCase purchases;
    private final RatingPublisher ratingPublisher;
    private final Clock clock;

    ReviewService(ReviewPort reviews, CheckPurchaseUseCase purchases, RatingPublisher ratingPublisher, Clock clock) {
        this.reviews = reviews;
        this.purchases = purchases;
        this.ratingPublisher = ratingPublisher;
        this.clock = clock;
    }

    @Override
    @Transactional(readOnly = true)
    public List<RatingResult> ratings(Set<UUID> productIds) {
        if (productIds.size() > MAX_PRODUCTS) {
            throw new DomainValidationException("productIds must be at most " + MAX_PRODUCTS);
        }
        return productIds.isEmpty() ? List.of() : reviews.ratings(productIds);
    }

    @Override
    @Transactional(readOnly = true)
    public RatingResult rating(UUID productId) {
        return reviews.ratings(Set.of(productId)).stream().findFirst().orElseGet(() -> RatingResult.none(productId));
    }

    @Override
    @Transactional(readOnly = true)
    public ReviewResult.Page reviews(UUID productId, ReviewSort sort, ReviewPageQuery query) {
        if (sort != ReviewSort.LATEST) {
            if (query.cursor() != null) {
                throw new DomainValidationException("cursor is only for sort=latest");
            }
            return page(query, (offset, limit) -> reviews.findVisible(productId, sort, offset, limit));
        }
        ReviewCursor after = query.cursor() == null ? null : ReviewCursor.parse(query.cursor());
        ReviewResult.Page page = page(
                query,
                (offset, limit) -> after == null
                        ? reviews.findVisible(productId, sort, offset, limit)
                        : reviews.findLatestAfter(productId, after, limit));
        if (!page.hasNext()) {
            return page;
        }
        ReviewResult last = page.items().getLast();
        return new ReviewResult.Page(page.items(), true, new ReviewCursor(last.createdAt(), last.id()).value());
    }

    @Override
    @Transactional(readOnly = true)
    public ReviewResult.Mine mine(UUID userId, UUID productId) {
        Optional<ReviewResult> review = reviews.find(userId, productId);
        boolean canWrite = review.map(r -> !r.hidden()).orElseGet(() -> purchases.hasPurchased(userId, productId));
        return new ReviewResult.Mine(canWrite, review.orElse(null));
    }

    // 산 뒤에 쓴 리뷰는 나중에 반품해도 고치고 지울 수 있다. 새로 쓸 때만 산 기록을 본다
    @Override
    @Transactional
    public ReviewResult write(UUID userId, UUID productId, ReviewContent content) {
        if (reviews.find(userId, productId).isEmpty() && !purchases.hasPurchased(userId, productId)) {
            throw new NotPurchasedException();
        }
        ReviewResult saved = reviews.save(
                        UuidCreator.getTimeOrderedEpoch(), userId, productId, content, clock.instant())
                .orElseThrow(ReviewHiddenException::new);
        ratingPublisher.publishIfChanged(productId);
        return saved;
    }

    @Override
    @Transactional
    public void delete(UUID userId, UUID productId) {
        if (reviews.deleteVisible(userId, productId)) {
            ratingPublisher.publishIfChanged(productId);
        } else if (reviews.find(userId, productId).isPresent()) {
            throw new ReviewHiddenException();
        }
    }

    @Override
    @Transactional(readOnly = true)
    public ReviewResult.Page all(ReviewPageQuery query) {
        return page(query, reviews::findAll);
    }

    @Override
    @Transactional
    public void setHidden(UUID reviewId, boolean hidden, UUID adminId) {
        UUID productId = reviews.setHidden(reviewId, hidden, adminId, clock.instant())
                .orElseThrow(() -> new ReviewNotFoundException(reviewId));
        ratingPublisher.publishIfChanged(productId);
    }

    @Override
    @Transactional
    public void reply(UUID reviewId, ReviewReply reply, UUID adminId) {
        if (reviews.saveReply(reviewId, reply, adminId, clock.instant())) {
            return;
        }
        throw reviews.exists(reviewId) ? new ReplyNotAllowedException() : new ReviewNotFoundException(reviewId);
    }

    @Override
    @Transactional
    public void deleteReply(UUID reviewId) {
        if (!reviews.deleteReply(reviewId)) {
            throw new ReviewNotFoundException(reviewId);
        }
    }

    // 하나 더 읽어 다음 쪽이 있는지 안다
    private static ReviewResult.Page page(ReviewPageQuery query, BiFunction<Long, Integer, List<ReviewResult>> load) {
        List<ReviewResult> rows = load.apply((long) query.page() * query.size(), query.size() + 1);
        boolean hasNext = rows.size() > query.size();
        return new ReviewResult.Page(hasNext ? rows.subList(0, query.size()) : rows, hasNext);
    }
}
