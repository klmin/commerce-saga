package com.klmin.commerce.orderservice.order.domain;

/**
 * 주문 Saga 단계.
 * <pre>
 * 정방향:  RESERVING_STOCK -> USING_COUPON -> USING_POINT -> AWAITING_PAYMENT -> PAYING -> COMPLETED
 *          (쿠폰이 없으면 USING_COUPON, 포인트 0 이면 USING_POINT, 결제 금액 0 이면 AWAITING_PAYMENT·PAYING 건너뜀.
 *           AWAITING_PAYMENT 는 사용자가 결제창에서 인증하기를 기다린다. 오지 않으면 역순 보상, ADR 0043)
 * 보상:    (실패) -> REFUNDING_POINT -> RESTORING_COUPON -> RELEASING_STOCK -> CANCELLED
 *          (결제 결과를 끝내 못 받아 포기하면 CANCELLING_PAYMENT 부터: 결제 취소 -> 포인트 환불 -> 쿠폰 복원 -> 재고 해제)
 *          (포인트를 차감하지 않았으면 REFUNDING_POINT, 쿠폰을 쓰지 않았으면 RESTORING_COUPON 건너뜀,
 *           단 쿠폰 사용 단계를 타임아웃으로 포기하면 RESTORING_COUPON 을 지난다. 재고 예약 실패면 바로 CANCELLED)
 * 사용자 취소 (ADR 0020):
 *          진행 중이면 다음 정방향 응답에서 위 보상으로 (결제 승인이면 CANCELLING_PAYMENT 부터)
 *          완료 후면 COMPLETED -> CANCELLING_PAYMENT -> REFUNDING_POINT -> RESTORING_COUPON -> RETURNING_STOCK -> CANCELLED
 *          (ADR 0024 이후 새 요청은 아래 부분 취소 경로를 쓴다. 배포 때 이미 이 단계에 있던 Saga 만 끝낸다)
 * 부분 취소·반품 (ADR 0024, 취소 건 하나씩):
 *          COMPLETED -> PARTIAL_REFUNDING_PAYMENT -> PARTIAL_REFUNDING_POINT -> PARTIAL_RESTORING_COUPON
 *                    -> PARTIAL_RETURNING_STOCK -> COMPLETED (남은 줄이 있으면) / CANCELLED (모든 줄이 취소됐으면)
 *          (현금 환불 0 이면 결제 단계, 포인트 환불 0 이면 포인트 단계를 건너뜀. 쿠폰 복원은 마지막 줄까지 취소하는
 *           취소 건이고 쿠폰을 썼을 때만, ADR 0028)
 * </pre>
 */
public enum SagaState {
    RESERVING_STOCK,
    /** 쿠폰 사용 (ADR 0028) */
    USING_COUPON,
    USING_POINT,
    /** 사용자의 결제 인증을 기다림 (ADR 0043). 보낸 커맨드가 없어 다시 보내지 않고, 오래 오지 않으면 역순 보상 */
    AWAITING_PAYMENT,
    PAYING,
    COMPLETED,
    CANCELLING_PAYMENT,
    REFUNDING_POINT,
    /** 보상: 쓴 쿠폰을 돌려줌 (ADR 0028) */
    RESTORING_COUPON,
    RELEASING_STOCK,
    /** 완료 후 취소의 마지막 단계: 팔린 재고를 다시 들인다 (ADR 0020) */
    RETURNING_STOCK,
    /** 부분 취소: 취소 건의 현금을 부분 환불 (ADR 0024) */
    PARTIAL_REFUNDING_PAYMENT,
    /** 부분 취소: 취소 건의 포인트를 돌려줌 (ADR 0024) */
    PARTIAL_REFUNDING_POINT,
    /** 부분 취소: 마지막 줄까지 취소하는 취소 건이 쿠폰을 돌려줌 (ADR 0028). 응답에 취소 건 id 가 없다 */
    PARTIAL_RESTORING_COUPON,
    /** 부분 취소: 취소 건의 줄을 가용 재고로 다시 들임 (ADR 0024) */
    PARTIAL_RETURNING_STOCK,
    CANCELLED;

    public boolean isFinished() {
        return this == COMPLETED || this == CANCELLED;
    }

    /** 되돌리는 단계. 타임아웃이면 포기하지 않고 같은 커맨드를 계속 다시 보낸다 */
    public boolean isCompensating() {
        return this == CANCELLING_PAYMENT || this == REFUNDING_POINT || this == RESTORING_COUPON
                || this == RELEASING_STOCK || this == RETURNING_STOCK || isPartialCancel();
    }

    /** 서비스 응답이 아니라 사용자를 기다리는 단계 (ADR 0043). 멈춘 Saga 경보·단계 타임아웃과 따로 본다 */
    public boolean isAwaitingUser() {
        return this == AWAITING_PAYMENT;
    }

    /** 부분 취소 단계 (취소 건을 처리 중) */
    public boolean isPartialCancel() {
        return this == PARTIAL_REFUNDING_PAYMENT || this == PARTIAL_REFUNDING_POINT || this == PARTIAL_RESTORING_COUPON
                || this == PARTIAL_RETURNING_STOCK;
    }

    /**
     * 응답의 취소 건 id 가 지금 처리 중인 취소 건과 같아야 하는 단계. 쿠폰 복원은 주문당 한 번이라
     * {@code CouponRestored} 에 취소 건 id 가 없다 (ADR 0028)
     */
    public boolean expectsCancellationId() {
        return isPartialCancel() && this != PARTIAL_RESTORING_COUPON;
    }
}
