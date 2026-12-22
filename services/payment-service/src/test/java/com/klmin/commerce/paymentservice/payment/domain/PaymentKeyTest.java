package com.klmin.commerce.paymentservice.payment.domain;

import com.klmin.commerce.paymentservice.common.error.DomainValidationException;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** 결제 인증 키 (ADR 0043): 없어도 되지만(가짜 PG 시절), 있으면 1~200자 */
class PaymentKeyTest {

    private static final UUID USER = UUID.fromString("01900000-0000-7000-8001-000000000001");
    private static final Instant NOW = Instant.parse("2026-12-21T00:00:00Z");

    private static Payment unknown(String paymentKey) {
        return Payment.unknown(UUID.randomUUID(), UUID.randomUUID(), USER, Money.of(1_000), paymentKey, NOW);
    }

    @Test
    void keepsPaymentKey_orNull() {
        assertThat(unknown("pk-1").paymentKey()).isEqualTo("pk-1");
        assertThat(unknown(null).paymentKey()).isNull();
        assertThat(Payment.cancelledBeforePayment(UUID.randomUUID(), UUID.randomUUID(), USER, Money.of(1_000), NOW)
                .paymentKey()).isNull();
    }

    @Test
    void rejectsBlankOrTooLongKey() {
        assertThatThrownBy(() -> unknown(" ")).isInstanceOf(DomainValidationException.class);
        assertThatThrownBy(() -> unknown("k".repeat(Payment.PAYMENT_KEY_MAX_LENGTH + 1)))
                .isInstanceOf(DomainValidationException.class);
        assertThat(unknown("k".repeat(Payment.PAYMENT_KEY_MAX_LENGTH)).paymentKey()).hasSize(200);
    }
}
