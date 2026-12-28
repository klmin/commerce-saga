package com.klmin.commerce.orderservice.review.adapter.in.web;

import com.klmin.commerce.orderservice.common.web.CurrentUserId;
import com.klmin.commerce.orderservice.review.application.port.in.HelpfulUseCase;
import com.klmin.commerce.orderservice.review.application.port.in.MyReviewUseCase;
import com.klmin.commerce.orderservice.review.application.port.in.RatingResult;
import com.klmin.commerce.orderservice.review.application.port.in.ReadReviewsUseCase;
import com.klmin.commerce.orderservice.review.application.port.in.ReviewPageQuery;
import com.klmin.commerce.orderservice.review.application.port.in.ReviewResult;
import com.klmin.commerce.orderservice.review.domain.ReviewContent;
import com.klmin.commerce.orderservice.review.domain.ReviewCursor;
import com.klmin.commerce.orderservice.review.domain.ReviewSort;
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
    private final HelpfulUseCase helpfuls;

    ReviewController(ReadReviewsUseCase reviews, MyReviewUseCase mine, HelpfulUseCase helpfuls) {
        this.reviews = reviews;
        this.mine = mine;
        this.helpfuls = helpfuls;
    }

    /** 상품 하나의 평점과 리뷰 한 쪽. 최신순은 cursor(앞 응답의 nextCursor)로, 도움순은 page 로 이어 읽는다 (ADR 0061) */
    @GetMapping
    ProductReviewsResponse productReviews(
            @RequestParam UUID productId,
            @RequestParam(defaultValue = "latest") String sort,
            @RequestParam(required = false) String cursor,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "10") int size) {
        ReviewSort order = ReviewSort.parse(sort);
        ReviewCursor after = cursor == null || cursor.isBlank() ? null : ReviewCursor.parse(cursor);
        ReviewResult.Page found = reviews.reviews(productId, order, new ReviewPageQuery(page, size, after));
        String nextCursor = null;
        if (order == ReviewSort.LATEST && found.hasNext()) {
            ReviewResult last = found.items().getLast();
            nextCursor = new ReviewCursor(last.createdAt(), last.id()).value();
        }
        return new ProductReviewsResponse(
                RatingResponse.from(reviews.rating(productId)),
                found.items().stream().map(ReviewResponse::from).toList(),
                found.hasNext(),
                nextCursor);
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

    /** 이 상품의 리뷰 가운데 내가 "도움돼요"를 누른 것 (ADR 0052). 공개 응답에는 회원별 값을 넣지 않는다 */
    @GetMapping("/me/{productId}/helpful")
    HelpfulResponse helpful(@CurrentUserId UUID userId, @PathVariable UUID productId) {
        return new HelpfulResponse(helpfuls.marked(userId, productId));
    }

    @PutMapping("/{reviewId}/helpful")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void markHelpful(@CurrentUserId UUID userId, @PathVariable UUID reviewId) {
        helpfuls.mark(userId, reviewId);
    }

    @DeleteMapping("/{reviewId}/helpful")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void unmarkHelpful(@CurrentUserId UUID userId, @PathVariable UUID reviewId) {
        helpfuls.unmark(userId, reviewId);
    }

    record HelpfulResponse(List<UUID> reviewIds) {}

    record WriteRequest(int rating, String body) {}

    record MyReviewResponse(boolean canWrite, MyReview review) {}

    record MyReview(int rating, String body, boolean hidden) {

        static MyReview from(ReviewResult r) {
            return new MyReview(r.rating(), r.body(), r.hidden());
        }
    }

    /** @param nextCursor 최신순에서 다음 쪽이 있을 때만 */
    record ProductReviewsResponse(
            RatingResponse rating, List<ReviewResponse> items, boolean hasNext, String nextCursor) {}

    /** @param counts 1점부터 5점까지의 평가 수 */
    record RatingResponse(UUID productId, double average, long ratings, long reviews, List<Long> counts) {

        static RatingResponse from(RatingResult r) {
            return new RatingResponse(r.productId(), r.average(), r.ratings(), r.reviews(), r.counts());
        }
    }

    record ReviewResponse(
            UUID id,
            UUID userId,
            int rating,
            String body,
            Instant createdAt,
            boolean edited,
            long helpful,
            ReplyResponse reply) {

        static ReviewResponse from(ReviewResult r) {
            return new ReviewResponse(
                    r.id(),
                    r.userId(),
                    r.rating(),
                    r.body(),
                    r.createdAt(),
                    r.updatedAt().isAfter(r.createdAt()),
                    r.helpful(),
                    r.reply() == null
                            ? null
                            : new ReplyResponse(r.reply().body(), r.reply().repliedAt()));
        }
    }

    /** 판매자 답글 (ADR 0053) */
    record ReplyResponse(String body, Instant repliedAt) {}
}
