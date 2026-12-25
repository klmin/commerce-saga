package com.klmin.commerce.orderservice.review.application.port.in;

import com.klmin.commerce.orderservice.review.domain.ReviewContent;
import java.util.UUID;

/** 내 리뷰 (ADR 0051). 늘 부른 회원의 것만 다룬다 */
public interface MyReviewUseCase {

    ReviewResult.Mine mine(UUID userId, UUID productId);

    /** 새로 쓰거나 고친다. 새로 쓰려면 그 상품을 샀어야 한다(아니면 422). 숨긴 리뷰면 409 */
    ReviewResult write(UUID userId, UUID productId, ReviewContent content);

    /** 없어도 성공이다. 숨긴 리뷰면 409 */
    void delete(UUID userId, UUID productId);
}
