package com.klmin.commerce.pointservice.point.application.port.out;

import com.klmin.commerce.pointservice.point.domain.PointRefund;
import com.klmin.commerce.pointservice.point.domain.Points;

import java.util.Optional;
import java.util.UUID;

/** 포인트 부분 환불 기록 (ADR 0024) */
public interface PointRefundPort {

    Optional<PointRefund> findByCancellationId(UUID cancellationId);

    /** 이 주문의 부분 환불 합. 계정 행을 잠근 트랜잭션에서 불러야 한도 검사가 맞다 */
    Points sumAmountByOrderId(UUID orderId);

    /** 같은 cancellationId 가 이미 있으면 예외 (동시에 처리된 같은 취소 건 중 하나만 커밋된다) */
    void insert(PointRefund refund);
}
