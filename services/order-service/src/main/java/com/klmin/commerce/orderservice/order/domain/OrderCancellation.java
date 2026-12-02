package com.klmin.commerce.orderservice.order.domain;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * 취소 건 (Order 애그리거트 내부, ADR 0024). 완료된 주문의 줄 단위 취소 요청 하나.
 * 어떤 줄을 취소했는지는 줄의 {@code cancellationId} 가 가진다 ({@link Order#productIdsOf}).
 * <p>
 * 환불 금액은 요청을 받을 때 정해 저장하고 커맨드에 그대로 싣는다(현금 먼저, 남으면 포인트). 보상은 실패하지 않으므로
 * 상태는 {@code REQUESTED} -> {@code COMPLETED} 뿐이다.
 *
 * @param id           취소 건 id (UUIDv7, 메시지에 실린다)
 * @param refundAmount 돌려줄 현금
 * @param refundPoint  돌려줄 포인트
 * @param reason       사용자가 적은 사유 (없으면 null)
 * @param completedAt  환불·재고 반환이 끝난 시각 (진행 중이면 null)
 */
public record OrderCancellation(UUID id, Money refundAmount, Points refundPoint, String reason, Status status,
                                Instant createdAt, Instant completedAt) {

    public enum Status {
        /** 환불·재고 반환 진행 중 */
        REQUESTED,
        /** 환불·재고 반환이 끝남 */
        COMPLETED
    }

    public OrderCancellation {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(refundAmount, "refundAmount");
        Objects.requireNonNull(refundPoint, "refundPoint");
        Objects.requireNonNull(status, "status");
        Objects.requireNonNull(createdAt, "createdAt");
        if (status == Status.COMPLETED && completedAt == null) {
            throw new IllegalArgumentException("completed cancellation requires completedAt");
        }
    }

    static OrderCancellation request(UUID id, Money refundAmount, Points refundPoint, String reason, Instant now) {
        return new OrderCancellation(id, refundAmount, refundPoint, reason, Status.REQUESTED, now, null);
    }

    public boolean isInProgress() {
        return status == Status.REQUESTED;
    }

    OrderCancellation complete(Instant now) {
        return new OrderCancellation(id, refundAmount, refundPoint, reason, Status.COMPLETED, createdAt, now);
    }
}
