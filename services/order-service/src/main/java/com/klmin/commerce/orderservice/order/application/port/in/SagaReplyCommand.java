package com.klmin.commerce.orderservice.order.application.port.in;

import com.klmin.commerce.orderservice.order.domain.SagaEventType;

import java.util.Objects;
import java.util.UUID;

/**
 * 참여 서비스 응답 (reason 은 실패 응답일 때만).
 *
 * @param cancellationId 부분 취소 응답의 취소 건 id (ADR 0024). 다른 응답은 null
 */
public record SagaReplyCommand(UUID orderId, SagaEventType type, String reason, UUID cancellationId) {

    public SagaReplyCommand {
        Objects.requireNonNull(orderId, "orderId");
        Objects.requireNonNull(type, "type");
    }

    public SagaReplyCommand(UUID orderId, SagaEventType type, String reason) {
        this(orderId, type, reason, null);
    }

    public static SagaReplyCommand of(UUID orderId, SagaEventType type) {
        return new SagaReplyCommand(orderId, type, null, null);
    }

    /** 부분 취소 응답 (ADR 0024) */
    public static SagaReplyCommand ofCancellation(UUID orderId, SagaEventType type, UUID cancellationId) {
        return new SagaReplyCommand(orderId, type, null, Objects.requireNonNull(cancellationId, "cancellationId"));
    }
}
