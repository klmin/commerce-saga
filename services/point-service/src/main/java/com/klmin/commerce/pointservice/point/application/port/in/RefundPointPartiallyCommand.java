package com.klmin.commerce.pointservice.point.application.port.in;

import java.util.UUID;

/** 포인트 부분 환불 요청 (ADR 0024). amount > 0 과 cancellationId 는 리스너가 먼저 검사한다 */
public record RefundPointPartiallyCommand(UUID orderId, UUID cancellationId, long amount) {
}
