package com.klmin.commerce.orderservice.review.application.port.in;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** @param helpful "도움돼요"를 누른 회원 수 (ADR 0052). @param reply 판매자 답글, 없으면 null */
public record ReviewResult(
        UUID id,
        UUID productId,
        UUID userId,
        int rating,
        String body,
        Instant createdAt,
        Instant updatedAt,
        boolean hidden,
        long helpful,
        Reply reply) {

    /** 답글과 쓰거나 마지막으로 고친 시각 (ADR 0053). 답글을 쓴 관리자는 밖으로 내보내지 않는다 */
    public record Reply(String body, Instant repliedAt) {}

    /** @param nextCursor 최신순으로 이어 읽을 자리 (ADR 0061). 다음 쪽이 없거나 page 로만 읽는 목록이면 null */
    public record Page(List<ReviewResult> items, boolean hasNext, String nextCursor) {

        public Page(List<ReviewResult> items, boolean hasNext) {
            this(items, hasNext, null);
        }
    }

    /** @param canWrite 지금 새로 쓰거나 고칠 수 있는지. @param review 쓴 것이 없으면 null */
    public record Mine(boolean canWrite, ReviewResult review) {}
}
