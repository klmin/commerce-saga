package com.klmin.commerce.orderservice.review.application.port.in;

import java.util.List;
import java.util.UUID;

/** 리뷰 "도움돼요" (ADR 0052). 늘 부른 회원의 것만 바꾸고, 여러 번 불러도 결과가 같다 */
public interface HelpfulUseCase {

    /** 화면에 보이는 리뷰가 아니면 404, 내가 쓴 리뷰면 422 */
    void mark(UUID userId, UUID reviewId);

    /** 누른 적이 없거나 없는 리뷰여도 성공이다 */
    void unmark(UUID userId, UUID reviewId);

    /** 이 상품의 리뷰 가운데 내가 누른 것 */
    List<UUID> marked(UUID userId, UUID productId);
}
