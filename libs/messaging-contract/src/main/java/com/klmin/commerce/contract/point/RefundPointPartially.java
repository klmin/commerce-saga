package com.klmin.commerce.contract.point;

import java.util.UUID;

/**
 * 커맨드(order -> point, 완료된 주문의 부분 취소): 이 취소 건만큼 쓴 포인트를 돌려줘라 (ADR 0024).
 * {@link RefundPoint}(주문의 포인트 사용을 통째로 되돌림)와 달리 금액만큼만 돌려준다. 금액은 order 가 정해 보낸다.
 * 같은 취소 건(cancellationId)이 여러 번 와도 한 번만 돌려주고 항상 {@link PointPartiallyRefunded} 로 응답한다.
 *
 * @param cancellationId 주문의 취소 건 id (UUIDv7). 응답에 그대로 돌려준다
 * @param amount         돌려줄 포인트 (> 0)
 */
public record RefundPointPartially(UUID orderId, UUID cancellationId, long amount) {

    public static final String TYPE = "RefundPointPartially";
}
