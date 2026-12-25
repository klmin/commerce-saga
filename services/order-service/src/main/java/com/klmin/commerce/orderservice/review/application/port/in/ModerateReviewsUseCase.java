package com.klmin.commerce.orderservice.review.application.port.in;

import java.util.UUID;

/** 관리자의 리뷰 관리 (ADR 0051) */
public interface ModerateReviewsUseCase {

    /** 숨긴 것과 별점만 남긴 평가까지, 최근에 쓰거나 고친 순서 */
    ReviewResult.Page all(ReviewPageQuery query);

    /** 이미 그 상태면 그대로 둔다. 없는 리뷰면 404 */
    void setHidden(UUID reviewId, boolean hidden, UUID adminId);
}
