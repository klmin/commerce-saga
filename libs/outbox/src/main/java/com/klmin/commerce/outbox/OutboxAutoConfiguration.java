package com.klmin.commerce.outbox;

import java.time.Clock;
import java.time.Duration;
import javax.sql.DataSource;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.SchedulingConfigurer;
import org.springframework.scheduling.config.ScheduledTaskRegistrar;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;

@AutoConfiguration(
        afterName = {
            "org.springframework.boot.jdbc.autoconfigure.DataSourceAutoConfiguration",
            "org.springframework.boot.kafka.autoconfigure.KafkaAutoConfiguration",
            "org.springframework.boot.jackson.autoconfigure.JacksonAutoConfiguration"
        })
@EnableConfigurationProperties(OutboxRelayProperties.class)
public class OutboxAutoConfiguration {

    @Bean
    @ConditionalOnMissingBean
    OutboxWriter outboxWriter(
            DataSource dataSource,
            ObjectProvider<JsonMapper> jsonMapper,
            OutboxRelayProperties props,
            ObjectProvider<OutboxTraceContext> traceContext) {
        // 스케줄러 relay 를 끄면 Debezium 이 WAL 로 발행하므로 넣고 바로 지운다
        return new OutboxWriter(
                JdbcClient.create(dataSource),
                jsonMapper.getIfAvailable(JsonMapper::new),
                !props.enabled(),
                traceContext.getIfAvailable(() -> OutboxTraceContext.NONE));
    }

    /** Micrometer 가 있으면 outbox 적체·slot WAL 적체를 메트릭으로 내보낸다 (/actuator/prometheus) */
    @Configuration(proxyBeanMethods = false)
    @ConditionalOnClass(name = "io.micrometer.core.instrument.MeterRegistry")
    static class MetricsConfiguration {

        @Bean
        @ConditionalOnMissingBean
        OutboxMetrics outboxMetrics(DataSource dataSource, ObjectProvider<Clock> clock) {
            return new OutboxMetrics(
                    JdbcClient.create(dataSource), clock.getIfAvailable(Clock::systemUTC), Duration.ofSeconds(2));
        }
    }

    /** OpenTelemetry API 가 있으면 outbox 에 넣는 시점의 traceparent 를 저장하고, relay 가 보낼 때 되살린다 (ADR 0029) */
    @Configuration(proxyBeanMethods = false)
    @ConditionalOnClass(name = "io.opentelemetry.api.trace.Span")
    static class TracingConfiguration {

        @Bean
        @ConditionalOnMissingBean
        OutboxTraceContext outboxTraceContext() {
            return new OpenTelemetryOutboxTraceContext();
        }
    }

    /** Debezium relay 모드(기본): 스케줄러 대신 커넥터가 WAL 로 발행한다. slot 이 없으면 기동 때 경고 */
    @Bean
    @ConditionalOnProperty(prefix = "outbox.relay", name = "enabled", havingValue = "false", matchIfMissing = true)
    DebeziumSlotCheck debeziumSlotCheck(DataSource dataSource) {
        return new DebeziumSlotCheck(JdbcClient.create(dataSource));
    }

    /** 스케줄러 relay (옵션). Kafka Connect 없이 띄울 때 outbox.relay.enabled=true */
    @Configuration(proxyBeanMethods = false)
    @EnableScheduling
    @ConditionalOnProperty(prefix = "outbox.relay", name = "enabled", havingValue = "true")
    static class SchedulerRelayConfiguration implements SchedulingConfigurer {

        private final ObjectProvider<SchedulerOutboxRelay> relay;
        private final OutboxRelayProperties props;

        SchedulerRelayConfiguration(ObjectProvider<SchedulerOutboxRelay> relay, OutboxRelayProperties props) {
            this.relay = relay;
            this.props = props;
        }

        @Bean
        @ConditionalOnMissingBean
        SchedulerOutboxRelay schedulerOutboxRelay(
                DataSource dataSource,
                KafkaTemplate<String, String> kafka,
                PlatformTransactionManager transactionManager,
                ObjectProvider<OutboxTraceContext> traceContext) {
            return new SchedulerOutboxRelay(
                    JdbcClient.create(dataSource),
                    kafka,
                    new TransactionTemplate(transactionManager),
                    props,
                    traceContext.getIfAvailable(() -> OutboxTraceContext.NONE));
        }

        @Override
        public void configureTasks(ScheduledTaskRegistrar registrar) {
            registrar.addFixedDelayTask(() -> relay.getObject().relayOnSchedule(), props.fixedDelay());
        }
    }
}
