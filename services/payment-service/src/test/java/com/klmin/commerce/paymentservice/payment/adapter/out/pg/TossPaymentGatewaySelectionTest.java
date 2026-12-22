package com.klmin.commerce.paymentservice.payment.adapter.out.pg;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import static org.assertj.core.api.Assertions.assertThat;

/** 토스 PG 는 {@code payment.gateway=toss} 일 때만 만들고, 그때 비밀 키가 없으면 기동하지 않는다 (ADR 0043) */
class TossPaymentGatewaySelectionTest {

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withUserConfiguration(TossPaymentGateway.class);

    @Test
    void notCreated_byDefault() {
        runner.run(context -> assertThat(context).doesNotHaveBean(TossPaymentGateway.class));
        runner.withPropertyValues("payment.gateway=fake")
                .run(context -> assertThat(context).doesNotHaveBean(TossPaymentGateway.class));
    }

    @Test
    void created_whenToss_withSecretKey() {
        runner.withPropertyValues("payment.gateway=toss", "payment.toss.secret-key=test_sk_dummy")
                .run(context -> assertThat(context).hasSingleBean(TossPaymentGateway.class));
    }

    @Test
    void failsToStart_whenToss_withoutSecretKey() {
        runner.withPropertyValues("payment.gateway=toss")
                .run(context -> assertThat(context).hasFailed());
    }
}
