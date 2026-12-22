package com.klmin.commerce.paymentservice.payment.domain;

import com.klmin.commerce.paymentservice.common.error.DomainValidationException;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** 부분 환불 한도·상태 규칙 (ADR 0024) */
class PaymentPartialRefundTest {

    private static final Instant NOW = Instant.parse("2026-12-02T00:00:00Z");
    private static final UUID USER = UUID.fromString("01900000-0000-7000-8001-000000000001");

    private static Payment approved(long amount) {
        return Payment.approved(UUID.randomUUID(), UUID.randomUUID(), USER, Money.of(amount), null, "tx", NOW);
    }

    @Test
    void approvedPayment_acceptsRefundsUpToTheAmount() {
        Payment payment = approved(10_000);

        assertThatCode(() -> payment.checkPartialRefund(Money.of(0), Money.of(4_000))).doesNotThrowAnyException();
        assertThatCode(() -> payment.checkPartialRefund(Money.of(6_000), Money.of(4_000))).doesNotThrowAnyException();
    }

    @Test
    void refundOverTheRemainingAmount_isRejected() {
        Payment payment = approved(10_000);

        assertThatThrownBy(() -> payment.checkPartialRefund(Money.of(6_000), Money.of(4_001)))
                .isInstanceOf(DomainValidationException.class)
                .hasMessageContaining("exceeds");
    }

    @Test
    void hugeRefund_afterEarlierRefund_isRejectedAsValidationErrorNotOverflow() {
        Payment payment = approved(10_000);

        assertThatThrownBy(() -> payment.checkPartialRefund(Money.of(1), Money.of(Long.MAX_VALUE)))
                .isInstanceOf(DomainValidationException.class)
                .hasMessageContaining("exceeds");
    }

    @Test
    void zeroRefund_isRejected() {
        assertThatThrownBy(() -> approved(10_000).checkPartialRefund(Money.of(0), Money.of(0)))
                .isInstanceOf(DomainValidationException.class);
    }

    @Test
    void notApprovedOrCancelledPayment_isRejected() {
        Payment declined = Payment.declined(UUID.randomUUID(), UUID.randomUUID(), USER, Money.of(10_000), null, "no", NOW);
        Payment unknown = Payment.unknown(UUID.randomUUID(), UUID.randomUUID(), USER, Money.of(10_000), null, NOW);
        Payment cancelled = approved(10_000);
        cancelled.requestCancel(NOW);

        for (Payment payment : new Payment[]{declined, unknown, cancelled}) {
            assertThatThrownBy(() -> payment.checkPartialRefund(Money.of(0), Money.of(1_000)))
                    .isInstanceOf(DomainValidationException.class);
        }
    }

    @Test
    void refund_isRequestedThenRefundedOnce() {
        UUID orderId = UUID.randomUUID();
        PaymentRefund refund = PaymentRefund.requested(UUID.randomUUID(), UUID.randomUUID(), orderId,
                UUID.randomUUID(), Money.of(3_000), NOW);

        assertThat(refund.isPending()).isTrue();
        assertThat(refund.matches(orderId, Money.of(3_000))).isTrue();
        assertThat(refund.matches(orderId, Money.of(2_000))).isFalse();
        assertThat(refund.markRefunded(NOW.plusSeconds(1))).isTrue();
        assertThat(refund.markRefunded(NOW.plusSeconds(2))).isFalse();
        assertThat(refund.status()).isEqualTo(PaymentRefundStatus.REFUNDED);
        assertThat(refund.updatedAt()).isEqualTo(NOW.plusSeconds(1));
    }
}
