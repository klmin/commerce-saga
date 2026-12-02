package com.klmin.commerce.contract.point;

import java.util.UUID;

/**
 * 응답(point -> order): 취소 건만큼 포인트를 돌려줬다 (ADR 0024).
 * 오케스트레이터는 지금 처리 중인 취소 건과 cancellationId 가 다르면 무시한다.
 */
public record PointPartiallyRefunded(UUID orderId, UUID cancellationId) {

    public static final String TYPE = "PointPartiallyRefunded";
}
