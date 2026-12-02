package com.klmin.commerce.paymentservice;

import com.klmin.commerce.contract.MessageHeaders;
import com.klmin.commerce.contract.Topics;
import com.klmin.commerce.contract.payment.Pay;
import com.klmin.commerce.contract.payment.PaymentApproved;
import com.klmin.commerce.contract.payment.PaymentPartiallyRefunded;
import com.klmin.commerce.contract.payment.RefundPaymentPartially;
import org.apache.kafka.clients.consumer.Consumer;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.kafka.core.ConsumerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.testcontainers.junit.jupiter.Testcontainers;
import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

/**
 * payment.command(RefundPaymentPartially) -> 부분 환불 기록 + 응답(outbox -> payment.reply) -> 보정이 PG 부분 환불 (ADR 0024).
 * 같은 취소 건을 다시 보내도 한 번만 환불하고, 결제 금액을 넘는 환불은 DLT 로 간다.
 */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@Testcontainers(disabledWithoutDocker = true)
class PartialRefundIntegrationTest {

    static final UUID USER_1 = UUID.fromString("01900000-0000-7000-8001-000000000001");

    @Autowired
    ConsumerFactory<String, String> consumerFactory;

    @Autowired
    KafkaTemplate<String, String> kafkaTemplate;

    @Autowired
    JsonMapper json;

    @Autowired
    JdbcClient jdbc;

    private Consumer<String, String> consumer;
    private final List<ConsumerRecord<String, String>> received = new ArrayList<>();

    @BeforeEach
    void subscribe() {
        consumer = consumerFactory.createConsumer("test-" + UUID.randomUUID(), "test");
        consumer.subscribe(List.of(Topics.PAYMENT_REPLY, Topics.PAYMENT_COMMAND + ".DLT"));
    }

    @AfterEach
    void close() {
        consumer.close();
    }

    @Test
    void partialRefund_repliesAndRefundsAtPgOnce_evenWhenTheSameCancellationComesAgain() {
        UUID orderId = UUID.randomUUID();
        send(Pay.TYPE, orderId, new Pay(orderId, USER_1, 10_000L));
        awaitMessages(orderId, Topics.PAYMENT_REPLY, PaymentApproved.TYPE, 1);
        UUID cancellationId = UUID.randomUUID();

        send(RefundPaymentPartially.TYPE, orderId, new RefundPaymentPartially(orderId, cancellationId, 4_000L));
        send(RefundPaymentPartially.TYPE, orderId, new RefundPaymentPartially(orderId, cancellationId, 4_000L));

        List<ConsumerRecord<String, String>> replies = awaitMessages(orderId, Topics.PAYMENT_REPLY,
                PaymentPartiallyRefunded.TYPE, 2);
        assertThat(replies).allMatch(r ->
                cancellationId.equals(json.readValue(r.value(), PaymentPartiallyRefunded.class).cancellationId()));
        await().atMost(Duration.ofSeconds(30)).untilAsserted(() -> assertThat(jdbc.sql(
                        "select status from payment_refunds where cancellation_id = ?")
                .param(cancellationId).query(String.class).single()).isEqualTo("REFUNDED"));
        assertThat(jdbc.sql("select amount from fake_pg_refunds where order_id = ?")
                .param(orderId).query(Long.class).list()).containsExactly(4_000L);
    }

    @Test
    void refundOverThePaymentAmount_goesToDlt() {
        UUID orderId = UUID.randomUUID();
        send(Pay.TYPE, orderId, new Pay(orderId, USER_1, 5_000L));
        awaitMessages(orderId, Topics.PAYMENT_REPLY, PaymentApproved.TYPE, 1);
        UUID cancellationId = UUID.randomUUID();

        send(RefundPaymentPartially.TYPE, orderId, new RefundPaymentPartially(orderId, cancellationId, 5_001L));

        awaitMessages(orderId, Topics.PAYMENT_COMMAND + ".DLT", RefundPaymentPartially.TYPE, 1);
        assertThat(jdbc.sql("select count(*) from payment_refunds where cancellation_id = ?")
                .param(cancellationId).query(Long.class).single()).isZero();
        assertThat(received).noneMatch(r -> Topics.PAYMENT_REPLY.equals(r.topic())
                && PaymentPartiallyRefunded.TYPE.equals(type(r)));
    }

    private void send(String type, UUID orderId, Object command) {
        ProducerRecord<String, String> record = new ProducerRecord<>(Topics.PAYMENT_COMMAND, orderId.toString(),
                json.writeValueAsString(command));
        record.headers().add(MessageHeaders.ID, UUID.randomUUID().toString().getBytes(StandardCharsets.UTF_8));
        record.headers().add(MessageHeaders.TYPE, type.getBytes(StandardCharsets.UTF_8));
        kafkaTemplate.send(record).join();
    }

    private List<ConsumerRecord<String, String>> awaitMessages(UUID orderId, String topic, String type, int count) {
        await().atMost(Duration.ofSeconds(30)).until(() -> {
            consumer.poll(Duration.ofMillis(200)).forEach(received::add);
            return matching(orderId, topic, type).size() >= count;
        });
        return matching(orderId, topic, type);
    }

    private List<ConsumerRecord<String, String>> matching(UUID orderId, String topic, String type) {
        return received.stream()
                .filter(r -> orderId.toString().equals(r.key()) && topic.equals(r.topic()) && type.equals(type(r)))
                .toList();
    }

    private static String type(ConsumerRecord<?, ?> record) {
        var header = record.headers().lastHeader(MessageHeaders.TYPE);
        return header == null ? null : new String(header.value(), StandardCharsets.UTF_8);
    }
}
