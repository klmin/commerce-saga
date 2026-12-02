package com.klmin.commerce.pointservice.point.application.port.in;

import java.util.UUID;

public interface RefundPointPartiallyUseCase {

    /**
     * 완료된 주문의 부분 취소: 취소 건만큼 포인트를 돌려주고 PointPartiallyRefunded 를 응답한다 (같은 트랜잭션, ADR 0024).
     * 같은 messageId 는 한 번만, 같은 취소 건은 한 번만 돌려주고 다시 오면 같은 응답을 보낸다.
     *
     * @throws com.klmin.commerce.pointservice.point.application.PartialPointRefundRejectedException 사용 기록과 맞지 않음
     */
    void refundPartially(UUID messageId, RefundPointPartiallyCommand command);
}
