package com.klmin.commerce.orderservice.review.adapter.in.web;

import com.klmin.commerce.orderservice.common.web.CurrentUserId;
import com.klmin.commerce.orderservice.review.application.port.in.ModerateReviewsUseCase;
import com.klmin.commerce.orderservice.review.application.port.in.ReviewPageQuery;
import com.klmin.commerce.orderservice.review.application.port.in.ReviewResult;
import com.klmin.commerce.orderservice.review.domain.ReviewReply;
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

/** 리뷰 숨기기·다시 보이기 (ADR 0051), 판매자 답글 (ADR 0053). ADMIN 만 (SecurityConfig 의 {@code /admin/**}) */
@RestController
@RequestMapping("/admin/reviews")
class AdminReviewController {

    private final ModerateReviewsUseCase reviews;

    AdminReviewController(ModerateReviewsUseCase reviews) {
        this.reviews = reviews;
    }

    @GetMapping
    ReviewResult.Page all(@RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "20") int size) {
        return reviews.all(new ReviewPageQuery(page, size));
    }

    @PutMapping("/{reviewId}/hidden")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void hide(@CurrentUserId UUID adminId, @PathVariable UUID reviewId) {
        reviews.setHidden(reviewId, true, adminId);
    }

    @DeleteMapping("/{reviewId}/hidden")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void show(@CurrentUserId UUID adminId, @PathVariable UUID reviewId) {
        reviews.setHidden(reviewId, false, adminId);
    }

    @PutMapping("/{reviewId}/reply")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void reply(@CurrentUserId UUID adminId, @PathVariable UUID reviewId, @RequestBody ReplyRequest request) {
        reviews.reply(reviewId, new ReviewReply(request.body()), adminId);
    }

    @DeleteMapping("/{reviewId}/reply")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void deleteReply(@PathVariable UUID reviewId) {
        reviews.deleteReply(reviewId);
    }

    record ReplyRequest(String body) {}
}
