package com.klmin.commerce.paymentservice.payment.application.service;

import com.klmin.commerce.paymentservice.payment.application.PartialRefundRejectedException;
import com.klmin.commerce.paymentservice.payment.application.port.in.PaymentFaultUseCase.Mode;
import com.klmin.commerce.paymentservice.payment.application.port.in.PaymentFaultUseCase.Settings;
import com.klmin.commerce.paymentservice.payment.application.port.in.PendingRefundResult;
import com.klmin.commerce.paymentservice.payment.application.port.in.RefundPaymentPartiallyCommand;
import com.klmin.commerce.paymentservice.payment.application.port.out.PaymentRefundPort;
import com.klmin.commerce.paymentservice.payment.application.service.PaymentServiceTest.InMemoryPayments;
import com.klmin.commerce.paymentservice.payment.application.service.PaymentServiceTest.RecordingReplies;
import com.klmin.commerce.paymentservice.payment.application.service.PaymentServiceTest.StubGateway;
import com.klmin.commerce.paymentservice.payment.domain.Money;
import com.klmin.commerce.paymentservice.payment.domain.Payment;
import com.klmin.commerce.paymentservice.payment.domain.PaymentRefund;
import com.klmin.commerce.paymentservice.payment.domain.PaymentRefundStatus;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** 부분 환불: 요청 기록·응답, 같은 취소 건 재요청, 한도, 보정 (ADR 0024) */
class PartialRefundServiceTest {

    private static final Instant NOW = Instant.parse("2026-12-02T00:00:00Z");

    private final InMemoryPayments payments = new InMemoryPayments();
    private final InMemoryRefunds refunds = new InMemoryRefunds();
    private final RecordingReplies replies = new RecordingReplies();
    private final StubGateway gateway = new StubGateway();
    private final InMemoryProcessedMessages processed = new InMemoryProcessedMessages();
    private final PaymentServiceTest.RecordingEvents events = new PaymentServiceTest.RecordingEvents();
    private final Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);
    private final RefundRetryService retryService = new RefundRetryService(payments, refunds, events, clock);
    private final PartialRefundService service = new PartialRefundService(
            new PartialRefundRecorder(payments, refunds, replies, events, processed, clock),
            refunds, payments, gateway, new PaymentReconcileProperties(Duration.ofMinutes(2), 100));

    private UUID approvedOrder(long amount) {
        UUID orderId = UUID.randomUUID();
        payments.insert(Payment.approved(UUID.randomUUID(), orderId, PaymentServiceTest.USER_1, Money.of(amount), null,
                "tx", NOW));
        return orderId;
    }

    @Test
    void request_recordsRefundAndReplies() {
        UUID orderId = approvedOrder(10_000);
        UUID cancellationId = UUID.randomUUID();

        service.refundPartially(UUID.randomUUID(), new RefundPaymentPartiallyCommand(orderId, cancellationId, 4_000));

        PaymentRefund refund = refunds.findByCancellationId(cancellationId).orElseThrow();
        assertThat(refund.status()).isEqualTo(PaymentRefundStatus.REQUESTED);
        assertThat(refund.amount()).isEqualTo(Money.of(4_000));
        assertThat(refund.id().version()).isEqualTo(7);
        assertThat(replies.log).containsExactly("partiallyRefunded:" + orderId + ":" + cancellationId);
        assertThat(gateway.partialRefunds).isEmpty();
        assertThat(events.log).containsExactly("started:" + cancellationId + ":4000");
    }

    @Test
    void sameMessageRedelivered_isSkipped_sameCancellationAgain_repliesWithoutSecondRefund() {
        UUID orderId = approvedOrder(10_000);
        UUID cancellationId = UUID.randomUUID();
        UUID messageId = UUID.randomUUID();
        RefundPaymentPartiallyCommand command = new RefundPaymentPartiallyCommand(orderId, cancellationId, 4_000);

        service.refundPartially(messageId, command);
        service.refundPartially(messageId, command);
        service.refundPartially(UUID.randomUUID(), command);

        assertThat(refunds.store).hasSize(1);
        assertThat(events.log).hasSize(1);
        assertThat(replies.log).hasSize(2).allMatch(r -> r.equals("partiallyRefunded:" + orderId + ":" + cancellationId));
    }

    @Test
    void severalCancellations_upToThePaymentAmount_thenOverLimitIsRejected() {
        UUID orderId = approvedOrder(10_000);

        service.refundPartially(UUID.randomUUID(), new RefundPaymentPartiallyCommand(orderId, UUID.randomUUID(), 6_000));
        service.refundPartially(UUID.randomUUID(), new RefundPaymentPartiallyCommand(orderId, UUID.randomUUID(), 4_000));
        UUID messageId = UUID.randomUUID();

        assertThatThrownBy(() -> service.refundPartially(messageId,
                new RefundPaymentPartiallyCommand(orderId, UUID.randomUUID(), 1)))
                .isInstanceOf(PartialRefundRejectedException.class)
                .hasMessageContaining("exceeds");
        assertThat(refunds.store).hasSize(2);
    }

    @Test
    void sameCancellationWithDifferentAmount_isRejected() {
        UUID orderId = approvedOrder(10_000);
        UUID cancellationId = UUID.randomUUID();
        service.refundPartially(UUID.randomUUID(), new RefundPaymentPartiallyCommand(orderId, cancellationId, 4_000));

        assertThatThrownBy(() -> service.refundPartially(UUID.randomUUID(),
                new RefundPaymentPartiallyCommand(orderId, cancellationId, 5_000)))
                .isInstanceOf(PartialRefundRejectedException.class);
    }

    @Test
    void missingOrCancelledPayment_isRejected() {
        assertThatThrownBy(() -> service.refundPartially(UUID.randomUUID(),
                new RefundPaymentPartiallyCommand(UUID.randomUUID(), UUID.randomUUID(), 1_000)))
                .isInstanceOf(PartialRefundRejectedException.class);

        UUID orderId = approvedOrder(10_000);
        Payment payment = payments.findByOrderId(orderId).orElseThrow();
        payment.requestCancel(NOW);
        payments.update(payment);
        assertThatThrownBy(() -> service.refundPartially(UUID.randomUUID(),
                new RefundPaymentPartiallyCommand(orderId, UUID.randomUUID(), 1_000)))
                .isInstanceOf(PartialRefundRejectedException.class);
    }

    @Test
    void reconcile_refundsAtPgOnceAndMarksRefunded() {
        UUID orderId = approvedOrder(10_000);
        UUID cancellationId = UUID.randomUUID();
        service.refundPartially(UUID.randomUUID(), new RefundPaymentPartiallyCommand(orderId, cancellationId, 4_000));

        List<PendingRefundResult> pending = service.findPendingRefunds();
        assertThat(pending).singleElement().satisfies(p -> assertThat(p.orderId()).isEqualTo(orderId));
        service.reconcileRefund(pending.getFirst().refundId());
        service.reconcileRefund(pending.getFirst().refundId());

        PaymentRefund refund = refunds.findByCancellationId(cancellationId).orElseThrow();
        assertThat(refund.status()).isEqualTo(PaymentRefundStatus.REFUNDED);
        assertThat(gateway.partialRefunds).containsExactly(Map.entry(refund.id(), Money.of(4_000)));
        assertThat(service.findPendingRefunds()).isEmpty();
        assertThat(events.log).containsExactly("started:" + cancellationId + ":4000",
                "completed:" + cancellationId + ":4000");
    }

    @Test
    void rejectedByPg_stopsRetrying_untilOperatorRetries() {
        UUID orderId = approvedOrder(10_000);
        UUID cancellationId = UUID.randomUUID();
        service.refundPartially(UUID.randomUUID(), new RefundPaymentPartiallyCommand(orderId, cancellationId, 4_000));
        gateway.change(new Settings(Mode.APPROVE, 0, true));

        service.findPendingRefunds().forEach(p -> service.reconcileRefund(p.refundId()));

        PaymentRefund failed = refunds.findByCancellationId(cancellationId).orElseThrow();
        assertThat(failed.status()).isEqualTo(PaymentRefundStatus.FAILED);
        assertThat(failed.reason()).isEqualTo("NOT_CANCELABLE_PAYMENT");
        assertThat(service.findPendingRefunds()).isEmpty();
        // 실패한 환불도 다시 시도할 돈이라 한도에 남는다
        assertThatThrownBy(() -> service.refundPartially(UUID.randomUUID(),
                new RefundPaymentPartiallyCommand(orderId, UUID.randomUUID(), 6_001)))
                .isInstanceOf(PartialRefundRejectedException.class);

        gateway.change(new Settings(Mode.APPROVE, 0));
        assertThat(retryService.retryFailedRefunds(orderId)).isEqualTo(1);
        service.findPendingRefunds().forEach(p -> service.reconcileRefund(p.refundId()));

        assertThat(refunds.findByCancellationId(cancellationId).orElseThrow().status())
                .isEqualTo(PaymentRefundStatus.REFUNDED);
        assertThat(gateway.refundAttempts).containsExactly(0, 1);
        assertThat(events.log).containsExactly("started:" + cancellationId + ":4000",
                "failed:" + cancellationId + ":4000:NOT_CANCELABLE_PAYMENT",
                "started:" + cancellationId + ":4000", "completed:" + cancellationId + ":4000");
    }

    /** payment_refunds 인메모리 대역 (cancellation_id 유니크) */
    static class InMemoryRefunds implements PaymentRefundPort {

        final Map<UUID, PaymentRefund> store = new LinkedHashMap<>();

        @Override
        public Optional<PaymentRefund> findByCancellationId(UUID cancellationId) {
            return store.values().stream().filter(r -> r.cancellationId().equals(cancellationId)).findFirst()
                    .map(InMemoryRefunds::copy);
        }

        @Override
        public Optional<PaymentRefund> findById(UUID id) {
            return Optional.ofNullable(store.get(id)).map(InMemoryRefunds::copy);
        }

        @Override
        public Optional<PaymentRefund> findByIdForUpdate(UUID id) {
            return findById(id);
        }

        @Override
        public List<PaymentRefund> findFailedByOrderIdForUpdate(UUID orderId) {
            return store.values().stream()
                    .filter(r -> r.orderId().equals(orderId) && r.status() == PaymentRefundStatus.FAILED)
                    .map(InMemoryRefunds::copy)
                    .toList();
        }

        @Override
        public Money sumAmountByPaymentId(UUID paymentId) {
            return Money.of(store.values().stream().filter(r -> r.paymentId().equals(paymentId))
                    .mapToLong(r -> r.amount().value()).sum());
        }

        @Override
        public List<PendingRefundResult> findPending(int limit) {
            return store.values().stream().filter(PaymentRefund::isPending)
                    .sorted(Comparator.comparing(PaymentRefund::updatedAt))
                    .limit(limit)
                    .map(r -> new PendingRefundResult(r.id(), r.orderId(), null))
                    .toList();
        }

        @Override
        public void insert(PaymentRefund refund) {
            if (findByCancellationId(refund.cancellationId()).isPresent()) {
                throw new IllegalStateException("duplicate cancellation");
            }
            store.put(refund.id(), copy(refund));
        }

        @Override
        public void update(PaymentRefund refund) {
            store.put(refund.id(), copy(refund));
        }

        private static PaymentRefund copy(PaymentRefund r) {
            return PaymentRefund.restore(r.id(), r.paymentId(), r.orderId(), r.cancellationId(), r.amount(),
                    r.status(), r.reason(), r.retries(), r.createdAt(), r.updatedAt());
        }
    }
}
