package com.klmin.commerce.orderservice.review.application.port.out;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface HelpfulPort {

    /** 화면에 보이는 리뷰를 쓴 회원. 트랜잭션이 끝날 때까지 그 리뷰를 숨기거나 지우지 못하게 잠근다 */
    Optional<UUID> lockVisibleAuthor(UUID reviewId);

    void insert(UUID reviewId, UUID userId, Instant now);

    void delete(UUID reviewId, UUID userId);

    List<UUID> findReviewIds(UUID userId, UUID productId);
}
