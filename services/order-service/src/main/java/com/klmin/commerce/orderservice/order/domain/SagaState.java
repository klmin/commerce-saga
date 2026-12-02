package com.klmin.commerce.orderservice.order.domain;

/**
 * 주문 Saga 단계.
 * <pre>
 * 정방향:  RESERVING_STOCK -> USING_POINT -> PAYING -> COMPLETED
 *          (포인트 0 이면 USING_POINT, 결제 금액 0 이면 PAYING 건너뜀)
 * 보상:    (실패) -> REFUNDING_POINT -> RELEASING_STOCK -> CANCELLED
 *          (결제 결과를 끝내 못 받아 포기하면 CANCELLING_PAYMENT 부터: 결제 취소 -> 포인트 환불 -> 재고 해제)
 *          (포인트를 차감하지 않았으면 REFUNDING_POINT 건너뜀, 재고 예약 실패면 바로 CANCELLED)
 * 사용자 취소 (ADR 0020):
 *          진행 중이면 다음 정방향 응답에서 위 보상으로 (결제 승인이면 CANCELLING_PAYMENT 부터)
 *          완료 후면 COMPLETED -> CANCELLING_PAYMENT -> REFUNDING_POINT -> RETURNING_STOCK -> CANCELLED
 *          (ADR 0024 이후 새 요청은 아래 부분 취소 경로를 쓴다. 배포 때 이미 이 단계에 있던 Saga 만 끝낸다)
 * 부분 취소·반품 (ADR 0024, 취소 건 하나씩):
 *          COMPLETED -> PARTIAL_REFUNDING_PAYMENT -> PARTIAL_REFUNDING_POINT -> PARTIAL_RETURNING_STOCK
 *                    -> COMPLETED (남은 줄이 있으면) / CANCELLED (모든 줄이 취소됐으면)
 *          (현금 환불 0 이면 결제 단계, 포인트 환불 0 이면 포인트 단계를 건너뜀)
 * </pre>
 */
public enum SagaState {
    RESERVING_STOCK,
    USING_POINT,
    PAYING,
    COMPLETED,
    CANCELLING_PAYMENT,
    REFUNDING_POINT,
    RELEASING_STOCK,
    /** 완료 후 취소의 마지막 단계: 팔린 재고를 다시 들인다 (ADR 0020) */
    RETURNING_STOCK,
    /** 부분 취소: 취소 건의 현금을 부분 환불 (ADR 0024) */
    PARTIAL_REFUNDING_PAYMENT,
    /** 부분 취소: 취소 건의 포인트를 돌려줌 (ADR 0024) */
    PARTIAL_REFUNDING_POINT,
    /** 부분 취소: 취소 건의 줄을 가용 재고로 다시 들임 (ADR 0024) */
    PARTIAL_RETURNING_STOCK,
    CANCELLED;

    public boolean isFinished() {
        return this == COMPLETED || this == CANCELLED;
    }

    /** 되돌리는 단계. 타임아웃이면 포기하지 않고 같은 커맨드를 계속 다시 보낸다 */
    public boolean isCompensating() {
        return this == CANCELLING_PAYMENT || this == REFUNDING_POINT || this == RELEASING_STOCK
                || this == RETURNING_STOCK || isPartialCancel();
    }

    /** 부분 취소 단계 (응답의 취소 건 id 가 지금 처리 중인 취소 건과 같아야 한다) */
    public boolean isPartialCancel() {
        return this == PARTIAL_REFUNDING_PAYMENT || this == PARTIAL_REFUNDING_POINT || this == PARTIAL_RETURNING_STOCK;
    }
}
