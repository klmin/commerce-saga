package com.klmin.commerce.orderservice.review.application.port.out;

import com.klmin.commerce.orderservice.review.application.port.in.RatingResult;
import com.klmin.commerce.orderservice.review.application.port.in.ReviewResult;
import com.klmin.commerce.orderservice.review.domain.ReviewContent;
import com.klmin.commerce.orderservice.review.domain.ReviewCursor;
import com.klmin.commerce.orderservice.review.domain.ReviewReply;
import com.klmin.commerce.orderservice.review.domain.ReviewSort;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

public interface ReviewPort {

    List<RatingResult> ratings(Set<UUID> productIds);

    List<ReviewResult> findVisible(UUID productId, ReviewSort sort, long offset, int limit);

    /** 최신순으로 그 자리 다음부터 */
    List<ReviewResult> findLatestAfter(UUID productId, ReviewCursor after, int limit);

    List<ReviewResult> findAll(long offset, int limit);

    Optional<ReviewResult> find(UUID userId, UUID productId);

    /** 없으면 넣고 있으면 고친다. 숨긴 리뷰면 바꾸지 않고 빈 값 */
    Optional<ReviewResult> save(UUID newId, UUID userId, UUID productId, ReviewContent content, Instant now);

    /** 숨긴 리뷰는 지우지 않는다. 지운 것이 없으면 false */
    boolean deleteVisible(UUID userId, UUID productId);

    /** @return 그 리뷰의 상품. 없는 리뷰면 빈 값 */
    Optional<UUID> setHidden(UUID reviewId, boolean hidden, UUID adminId, Instant now);

    boolean exists(UUID reviewId);

    /** 글이 있는 리뷰가 아니면 false */
    boolean saveReply(UUID reviewId, ReviewReply reply, UUID adminId, Instant now);

    /** 없는 리뷰면 false */
    boolean deleteReply(UUID reviewId);
}
