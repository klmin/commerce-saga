package com.klmin.commerce.pointservice;

import com.klmin.commerce.contract.MessageHeaders;
import com.klmin.commerce.contract.Topics;
import com.klmin.commerce.contract.point.PointPartiallyRefunded;
import com.klmin.commerce.contract.point.PointUsed;
import com.klmin.commerce.contract.point.RefundPointPartially;
import com.klmin.commerce.contract.point.UsePoint;
import com.klmin.commerce.pointservice.point.application.port.in.GetPointBalanceUseCase;
import com.klmin.commerce.pointservice.point.application.port.in.ListMyPointHistoryQuery;
import com.klmin.commerce.pointservice.point.application.port.in.ListMyPointHistoryUseCase;
import com.klmin.commerce.pointservice.point.application.port.in.PointHistoryEntryResult;
import org.apache.kafka.clients.consumer.Consumer;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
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
 * point.command(RefundPointPartially) -> 잔액 증가 + point_refunds + 응답(outbox -> point.reply) (ADR 0024).
 * 같은 취소 건을 다시 보내도 한 번만 돌려주고, 사용한 포인트를 넘는 환불은 DLT 로 간다. 계정은 V2 시드 user3.
 */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@Testcontainers(disabledWithoutDocker = true)
class PointPartialRefundIntegrationTest {

    static final UUID USER_3 = UUID.fromString("01900000-0000-7000-8001-000000000003");

    @Autowired
    GetPointBalanceUseCase getPointBalanceUseCase;

    @Autowired
    ListMyPointHistoryUseCase listMyPointHistoryUseCase;

    @Autowired
    ConsumerFactory<String, String> consumerFactory;

    @Autowired
    KafkaTemplate<String, String> kafkaTemplate;

    @Autowired
    JsonMapper json;

    @Autowired
    JdbcTemplate jdbc;

    private Consumer<String, String> consumer;
    private final List<ConsumerRecord<String, String>> received = new ArrayList<>();

    @BeforeEach
    void subscribe() {
        consumer = consumerFactory.createConsumer("test-" + UUID.randomUUID(), "test");
        consumer.subscribe(List.of(Topics.POINT_REPLY, Topics.POINT_COMMAND + ".DLT"));
    }

    @AfterEach
    void close() {
        consumer.close();
    }

    @Test
    void partialRefund_returnsPointsOnce_andShowsInHistory() {
        UUID orderId = UUID.randomUUID();
        send(orderId, UsePoint.TYPE, new UsePoint(orderId, USER_3, 1_000L));
        awaitMessages(orderId, Topics.POINT_REPLY, PointUsed.TYPE, 1);
        long afterUse = balance();
        UUID cancellationId = UUID.randomUUID();

        send(orderId, RefundPointPartially.TYPE, new RefundPointPartially(orderId, cancellationId, 400L));
        send(orderId, RefundPointPartially.TYPE, new RefundPointPartially(orderId, cancellationId, 400L));

        List<ConsumerRecord<String, String>> replies = awaitMessages(orderId, Topics.POINT_REPLY,
                PointPartiallyRefunded.TYPE, 2);
        assertThat(replies).allMatch(r ->
                cancellationId.equals(json.readValue(r.value(), PointPartiallyRefunded.class).cancellationId()));
        assertThat(balance()).isEqualTo(afterUse + 400L);
        List<PointHistoryEntryResult> history = listMyPointHistoryUseCase.listMyHistory(
                new ListMyPointHistoryQuery(USER_3, null, 50));
        assertThat(history).filteredOn(e -> "PARTIAL_REFUND".equals(e.kind()))
                .singleElement()
                .satisfies(e -> {
                    assertThat(e.orderId()).isEqualTo(orderId);
                    assertThat(e.amount()).isEqualTo(400L);
                    assertThat(e.status()).isEqualTo("REFUNDED");
                });
    }

    @Test
    void refundOverUsedPoints_goesToDlt_withoutChangingBalance() {
        UUID orderId = UUID.randomUUID();
        send(orderId, UsePoint.TYPE, new UsePoint(orderId, USER_3, 500L));
        awaitMessages(orderId, Topics.POINT_REPLY, PointUsed.TYPE, 1);
        long afterUse = balance();
        UUID cancellationId = UUID.randomUUID();

        send(orderId, RefundPointPartially.TYPE, new RefundPointPartially(orderId, cancellationId, 501L));

        awaitMessages(orderId, Topics.POINT_COMMAND + ".DLT", RefundPointPartially.TYPE, 1);
        assertThat(balance()).isEqualTo(afterUse);
        assertThat(jdbc.queryForObject("select count(*) from point_refunds where cancellation_id = ?", Long.class,
                cancellationId)).isZero();
    }

    private long balance() {
        return getPointBalanceUseCase.getBalance(USER_3).balance().value();
    }

    private void send(UUID orderId, String type, Object command) {
        ProducerRecord<String, String> record = new ProducerRecord<>(Topics.POINT_COMMAND, orderId.toString(),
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
