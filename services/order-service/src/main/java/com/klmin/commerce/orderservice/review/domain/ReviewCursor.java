package com.klmin.commerce.orderservice.review.domain;

import com.klmin.commerce.orderservice.common.error.DomainValidationException;
import java.time.DateTimeException;
import java.time.Instant;
import java.util.UUID;

/**
 * 최신순으로 이어 읽을 자리 = 마지막으로 본 리뷰의 쓴 시각과 id (ADR 0061). 고쳐도 바뀌지 않는 값이고,
 * 그 리뷰가 지워졌어도 자리를 찾을 수 있게 id 만이 아니라 시각도 담는다
 */
public record ReviewCursor(Instant createdAt, UUID id) {

    // DB 와 Timestamp 가 다룰 수 있는 범위
    private static final Instant MAX = Instant.parse("9999-12-31T00:00:00Z");

    public ReviewCursor {
        if (createdAt.isBefore(Instant.EPOCH) || createdAt.isAfter(MAX)) {
            throw invalid();
        }
    }

    public static ReviewCursor parse(String value) {
        String[] parts = value.split("_", -1);
        if (parts.length != 2) {
            throw invalid();
        }
        try {
            return new ReviewCursor(Instant.parse(parts[0]), UUID.fromString(parts[1]));
        } catch (DateTimeException | IllegalArgumentException e) {
            throw invalid();
        }
    }

    public String value() {
        return createdAt + "_" + id;
    }

    private static DomainValidationException invalid() {
        return new DomainValidationException("cursor is invalid");
    }
}
