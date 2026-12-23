package com.klmin.commerce.paymentservice.payment.adapter.out.persistence;

import com.klmin.commerce.outbox.OutboxTraceContext;
import com.klmin.commerce.paymentservice.payment.application.port.in.PendingRefundResult;
import com.klmin.commerce.paymentservice.payment.application.port.out.PaymentRefundPort;
import com.klmin.commerce.paymentservice.payment.domain.Money;
import com.klmin.commerce.paymentservice.payment.domain.PaymentRefund;
import jakarta.persistence.EntityManager;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Component
class PaymentRefundPersistenceAdapter implements PaymentRefundPort {

    private final PaymentRefundJpaRepository repository;
    private final EntityManager entityManager;
    private final OutboxTraceContext traceContext;

    PaymentRefundPersistenceAdapter(PaymentRefundJpaRepository repository, EntityManager entityManager,
                                    ObjectProvider<OutboxTraceContext> traceContext) {
        this.repository = repository;
        this.entityManager = entityManager;
        this.traceContext = traceContext.getIfAvailable(() -> OutboxTraceContext.NONE);
    }

    @Override
    public Optional<PaymentRefund> findByCancellationId(UUID cancellationId) {
        return repository.findByCancellationId(cancellationId).map(PaymentRefundPersistenceAdapter::toDomain);
    }

    @Override
    public Optional<PaymentRefund> findById(UUID id) {
        return repository.findById(id).map(PaymentRefundPersistenceAdapter::toDomain);
    }

    @Override
    public Optional<PaymentRefund> findByIdForUpdate(UUID id) {
        return repository.findByIdForUpdate(id).map(PaymentRefundPersistenceAdapter::toDomain);
    }

    @Override
    public List<PaymentRefund> findFailedByOrderIdForUpdate(UUID orderId) {
        return repository.findFailedByOrderIdForUpdate(orderId).stream()
                .map(PaymentRefundPersistenceAdapter::toDomain)
                .toList();
    }

    @Override
    public Money sumAmountByPaymentId(UUID paymentId) {
        return Money.of(repository.sumAmountByPaymentId(paymentId));
    }

    @Override
    public List<PendingRefundResult> findPending(int limit) {
        return repository.findPending(Limit.of(limit)).stream()
                .map(r -> new PendingRefundResult(r.getId(), r.getOrderId(), r.getTraceparent()))
                .toList();
    }

    // 새 환불은 항상 persist 하고 바로 flush 해서 cancellation_id 유니크 위반(같은 취소 건의 동시 처리)이
    // 이 트랜잭션 안에서 드러나게 한다 (재시도되면 기록된 환불을 보고 같은 응답)
    @Override
    public void insert(PaymentRefund refund) {
        entityManager.persist(new PaymentRefundJpaEntity(refund.id(), refund.paymentId(), refund.orderId(),
                refund.cancellationId(), refund.amount().value(), refund.status(), refund.reason(), refund.retries(),
                refund.createdAt(), refund.updatedAt(), traceContext.currentTraceparent()));
        entityManager.flush();
    }

    @Override
    public void update(PaymentRefund refund) {
        PaymentRefundJpaEntity entity = repository.findById(refund.id())
                .orElseThrow(() -> new IllegalStateException("payment refund not found: " + refund.id()));
        entity.change(refund.status(), refund.reason(), refund.retries(), refund.updatedAt());
    }

    private static PaymentRefund toDomain(PaymentRefundJpaEntity e) {
        return PaymentRefund.restore(e.getId(), e.getPaymentId(), e.getOrderId(), e.getCancellationId(),
                Money.of(e.getAmount()), e.getStatus(), e.getReason(), e.getRetries(), e.getCreatedAt(), e.getUpdatedAt());
    }
}
