package com.klmin.commerce.orderservice.review.application.port.in;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** @param helpful "도움돼요"를 누른 회원 수 (ADR 0052) */
public record ReviewResult(
        UUID id,
        UUID productId,
        UUID userId,
        int rating,
        String body,
        Instant createdAt,
        Instant updatedAt,
        boolean hidden,
        long helpful) {

    public record Page(List<ReviewResult> items, boolean hasNext) {}

    /** @param canWrite 지금 새로 쓰거나 고칠 수 있는지. @param review 쓴 것이 없으면 null */
    public record Mine(boolean canWrite, ReviewResult review) {}
}
