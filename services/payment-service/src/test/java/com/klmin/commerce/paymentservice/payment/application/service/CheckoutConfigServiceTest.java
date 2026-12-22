package com.klmin.commerce.paymentservice.payment.application.service;

import com.klmin.commerce.paymentservice.payment.application.port.in.GetCheckoutConfigUseCase.CheckoutConfig;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** 결제창 설정은 결제 승인에 쓰는 PG 를 따른다 (ADR 0043) */
class CheckoutConfigServiceTest {

    @Test
    void fake_byDefault_withoutClientKey() {
        assertThat(new CheckoutConfigService("fake", "").checkoutConfig()).isEqualTo(new CheckoutConfig("fake", null));
        assertThat(new CheckoutConfigService("anything", "test_gck_x").checkoutConfig().gateway()).isEqualTo("fake");
    }

    @Test
    void toss_withClientKey() {
        assertThat(new CheckoutConfigService("toss", "test_gck_x").checkoutConfig())
                .isEqualTo(new CheckoutConfig("toss", "test_gck_x"));
    }

    @Test
    void toss_withoutClientKey_failsToStart() {
        assertThatThrownBy(() -> new CheckoutConfigService("toss", " ")).isInstanceOf(IllegalStateException.class);
    }
}
