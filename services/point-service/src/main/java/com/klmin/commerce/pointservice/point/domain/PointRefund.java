package com.klmin.commerce.pointservice.point.domain;

import com.klmin.commerce.pointservice.common.error.DomainValidationException;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * 완료된 주문의 부분 취소 하나에 대한 포인트 부분 환불 기록 (ADR 0024). 주문의 취소 건(cancellationId)마다 하나라
 * 같은 취소 건을 두 번 돌려주지 않는다. 한 번 기록하면 바뀌지 않는다 (잔액 증가와 같은 트랜잭션).
 * 한도(사용한 포인트 - 앞선 부분 환불 합)는 {@link PointUsage#checkPartialRefund} 로 검사한다.
 */
public record PointRefund(UUID id, UUID cancellationId, UUID orderId, UserId userId, Points amount,
                          Instant createdAt) {

    public PointRefund {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(cancellationId, "cancellationId");
        Objects.requireNonNull(orderId, "orderId");
        Objects.requireNonNull(userId, "userId");
        if (!Objects.requireNonNull(amount, "amount").isPositive()) {
            throw new DomainValidationException("refund points must be positive");
        }
        Objects.requireNonNull(createdAt, "createdAt");
    }

    /** 같은 취소 건으로 다시 온 요청이 처음 요청과 같은가 (주문·포인트). 다르면 데이터 불일치다 */
    public boolean matches(UUID orderId, Points amount) {
        return this.orderId.equals(orderId) && this.amount.equals(amount);
    }
}
