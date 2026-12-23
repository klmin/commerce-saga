package com.klmin.commerce.paymentservice.payment.adapter.out.persistence;

import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

interface PaymentRefundJpaRepository extends JpaRepository<PaymentRefundJpaEntity, UUID> {

    Optional<PaymentRefundJpaEntity> findByCancellationId(UUID cancellationId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select r from PaymentRefundJpaEntity r where r.id = :id")
    Optional<PaymentRefundJpaEntity> findByIdForUpdate(@Param("id") UUID id);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            select r from PaymentRefundJpaEntity r
            where r.orderId = :orderId
              and r.status = com.klmin.commerce.paymentservice.payment.domain.PaymentRefundStatus.FAILED
            order by r.id
            """)
    List<PaymentRefundJpaEntity> findFailedByOrderIdForUpdate(@Param("orderId") UUID orderId);

    @Query("select coalesce(sum(r.amount), 0) from PaymentRefundJpaEntity r where r.paymentId = :paymentId")
    long sumAmountByPaymentId(@Param("paymentId") UUID paymentId);

    // 부분 인덱스(idx_payment_refunds_pending)와 같은 조건을 리터럴로 둔다
    @Query("""
            select r.id as id, r.orderId as orderId, r.traceparent as traceparent from PaymentRefundJpaEntity r
            where r.status = com.klmin.commerce.paymentservice.payment.domain.PaymentRefundStatus.REQUESTED
            order by r.updatedAt
            """)
    List<PendingRefundRow> findPending(Limit limit);

    interface PendingRefundRow {
        UUID getId();

        UUID getOrderId();

        String getTraceparent();
    }
}
