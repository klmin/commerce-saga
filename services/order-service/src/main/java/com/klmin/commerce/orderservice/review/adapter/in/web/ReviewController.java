package com.klmin.commerce.orderservice.review.adapter.in.web;

import com.klmin.commerce.orderservice.common.web.CurrentUserId;
import com.klmin.commerce.orderservice.review.application.port.in.MyReviewUseCase;
import com.klmin.commerce.orderservice.review.application.port.in.RatingResult;
import com.klmin.commerce.orderservice.review.application.port.in.ReadReviewsUseCase;
import com.klmin.commerce.orderservice.review.application.port.in.ReviewPageQuery;
import com.klmin.commerce.orderservice.review.application.port.in.ReviewResult;
import com.klmin.commerce.orderservice.review.domain.ReviewContent;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * 상품 평점과 리뷰 (ADR 0051). 읽기는 로그인 없이(SecurityConfig), {@code /reviews/me/**} 는 토큰의 회원 것만.
 * 쓴 사람은 id 로만 준다. 이름은 화면이 auth-service 에서 지금 닉네임을 읽는다
 */
@RestController
@RequestMapping("/reviews")
class ReviewController {

    private final ReadReviewsUseCase reviews;
    private final MyReviewUseCase mine;

    ReviewController(ReadReviewsUseCase reviews, MyReviewUseCase mine) {
        this.reviews = reviews;
        this.mine = mine;
    }

    /** 상품 하나의 평점과 리뷰 한 쪽 */
    @GetMapping
    ProductReviewsResponse productReviews(
            @RequestParam UUID productId,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "10") int size) {
        ReviewResult.Page found = reviews.reviews(productId, new ReviewPageQuery(page, size));
        return new ProductReviewsResponse(
                RatingResponse.from(reviews.rating(productId)),
                found.items().stream().map(ReviewResponse::from).toList(),
                found.hasNext());
    }

    /** 상품 목록에 붙일 평점. 평가가 없는 상품은 빠진다 */
    @GetMapping("/ratings")
    List<RatingResponse> ratings(@RequestParam Set<UUID> productIds) {
        return reviews.ratings(productIds).stream().map(RatingResponse::from).toList();
    }

    @GetMapping("/me/{productId}")
    MyReviewResponse mine(@CurrentUserId UUID userId, @PathVariable UUID productId) {
        ReviewResult.Mine found = mine.mine(userId, productId);
        return new MyReviewResponse(found.canWrite(), found.review() == null ? null : MyReview.from(found.review()));
    }

    @PutMapping("/me/{productId}")
    MyReview write(@CurrentUserId UUID userId, @PathVariable UUID productId, @RequestBody WriteRequest request) {
        return MyReview.from(mine.write(userId, productId, new ReviewContent(request.rating(), request.body())));
    }

    @DeleteMapping("/me/{productId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void delete(@CurrentUserId UUID userId, @PathVariable UUID productId) {
        mine.delete(userId, productId);
    }

    record WriteRequest(int rating, String body) {}

    record MyReviewResponse(boolean canWrite, MyReview review) {}

    record MyReview(int rating, String body, boolean hidden) {

        static MyReview from(ReviewResult r) {
            return new MyReview(r.rating(), r.body(), r.hidden());
        }
    }

    record ProductReviewsResponse(RatingResponse rating, List<ReviewResponse> items, boolean hasNext) {}

    /** @param counts 1점부터 5점까지의 평가 수 */
    record RatingResponse(UUID productId, double average, long ratings, long reviews, List<Long> counts) {

        static RatingResponse from(RatingResult r) {
            return new RatingResponse(r.productId(), r.average(), r.ratings(), r.reviews(), r.counts());
        }
    }

    record ReviewResponse(UUID id, UUID userId, int rating, String body, Instant createdAt, boolean edited) {

        static ReviewResponse from(ReviewResult r) {
            return new ReviewResponse(
                    r.id(),
                    r.userId(),
                    r.rating(),
                    r.body(),
                    r.createdAt(),
                    r.updatedAt().isAfter(r.createdAt()));
        }
    }
}
