package com.klmin.commerce.paymentservice.payment.application.port.out;

import com.klmin.commerce.paymentservice.payment.application.port.in.PendingRefundResult;
import com.klmin.commerce.paymentservice.payment.domain.Money;
import com.klmin.commerce.paymentservice.payment.domain.PaymentRefund;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** 부분 환불 저장 (ADR 0024) */
public interface PaymentRefundPort {

    Optional<PaymentRefund> findByCancellationId(UUID cancellationId);

    Optional<PaymentRefund> findById(UUID id);

    /** 환불 행을 비관적 락으로 잠가 가져온다. 여러 인스턴스의 보정이 같은 환불을 끝냄으로 두 번 바꾸지 않게 */
    Optional<PaymentRefund> findByIdForUpdate(UUID id);

    /** 이 주문의 실패한 환불을 잠가 가져온다 (운영자 재시도, ADR 0045) */
    List<PaymentRefund> findFailedByOrderIdForUpdate(UUID orderId);

    /** 이 결제의 부분 환불 합 (상태 무관). 결제 행을 잠근 트랜잭션에서 불러야 한도 검사가 맞다 */
    Money sumAmountByPaymentId(UUID paymentId);

    /** PG 환불이 남은 환불 (오래된 순, 최대 limit 개). 잠그지 않는다 */
    List<PendingRefundResult> findPending(int limit);

    /** 같은 cancellationId 가 이미 있으면 예외 (동시에 처리된 같은 취소 건 중 하나만 커밋된다). 지금 trace 문맥도 저장한다 */
    void insert(PaymentRefund refund);

    /** {@link #findByIdForUpdate} 로 같은 트랜잭션에서 잠근 환불을 저장한다 */
    void update(PaymentRefund refund);
}
