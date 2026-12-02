package com.klmin.commerce.paymentservice.payment.application.port.in;

import java.util.List;
import java.util.UUID;

/** 부분 환불 보정: 요청만 기록된 환불을 PG 에서 환불하고 끝냄으로 바꾼다 (ADR 0024) */
public interface ReconcilePartialRefundsUseCase {

    /** PG 환불이 남은 환불 (오래된 순, 한 번에 batch-size 개) */
    List<PendingRefundResult> findPendingRefunds();

    /** 환불 하나를 보정한다. PG 호출은 트랜잭션 밖, 결과 반영은 환불 행을 잠근 트랜잭션에서 */
    void reconcileRefund(UUID refundId);
}
