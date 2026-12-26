package com.klmin.commerce.outbox;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.transaction.PlatformTransactionManager;

/** relay 설정이 없으면 Debezium, 켜면 스케줄러 (ADR 0004) */
class OutboxAutoConfigurationTest {

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(OutboxAutoConfiguration.class))
            .withBean(DataSource.class, () -> mock(DataSource.class))
            .withBean(KafkaTemplate.class, () -> mock(KafkaTemplate.class))
            .withBean(PlatformTransactionManager.class, () -> mock(PlatformTransactionManager.class));

    @Test
    void 설정이_없으면_Debezium_이라_스케줄러가_뜨지_않는다() {
        runner.run(context ->
                assertThat(context).hasSingleBean(DebeziumSlotCheck.class).doesNotHaveBean(SchedulerOutboxRelay.class));
    }

    @Test
    void 켜면_스케줄러가_보낸다() {
        runner.withPropertyValues("outbox.relay.enabled=true", "outbox.relay.fixed-delay=1h")
                .run(context -> assertThat(context)
                        .hasSingleBean(SchedulerOutboxRelay.class)
                        .doesNotHaveBean(DebeziumSlotCheck.class));
    }
}
