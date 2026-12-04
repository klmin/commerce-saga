package com.klmin.commerce.inventoryservice;

import com.klmin.commerce.contract.MessageHeaders;
import com.klmin.commerce.contract.Topics;
import com.klmin.commerce.contract.inventory.ReserveStock;
import com.klmin.commerce.contract.inventory.StockReservationFailed;
import com.klmin.commerce.contract.inventory.StockReserved;
import com.klmin.commerce.inventoryservice.common.error.NonRetryableMessageException;
import org.apache.kafka.clients.consumer.Consumer;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.producer.ProducerRecord;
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
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

/**
 * 재고 커맨드 묶음 커밋 (ADR 0027): 한꺼번에 몰린 예약이 묶음으로 처리돼도 정합성(재고만큼만 예약, 주문마다 응답 하나, 품절 전환
 * 한 번)이 같고, 묶음 가운데 계약에 맞지 않는 메시지가 있으면 그 메시지만 DLT 로 가고 나머지는 처리된다(한 건씩 다시 처리).
 * 응답은 묶음과 상관없이 그 커맨드의 trace 를 잇는다
 */
@SpringBootTest(properties = "inventory.command.batch-size=50")
@Import(TestcontainersConfiguration.class)
@Testcontainers(disabledWithoutDocker = true)
class CommandBatchIntegrationTest {

    @Autowired
    KafkaTemplate<String, String> kafkaTemplate;

    @Autowired
    ConsumerFactory<String, String> consumerFactory;

    @Autowired
    JsonMapper json;

    @Autowired
    JdbcTemplate jdbc;

    @Test
    void burstOfReservations_reservesOnlyAvailable_andPoisonGoesToDltAlone() {
        UUID product = UUID.randomUUID();
        jdbc.update("insert into stocks (product_id, available, reserved, updated_at, availability_version) "
                + "values (?, 10, 0, now(), 1)", product);
        List<UUID> orders = new ArrayList<>();
        UUID poisonKey = UUID.randomUUID();
        try (Consumer<String, String> replies = consumerFactory.createConsumer("test-" + UUID.randomUUID(), "test");
             Consumer<String, String> dlt = consumerFactory.createConsumer("test-dlt-" + UUID.randomUUID(), "test")) {
            replies.subscribe(List.of(Topics.INVENTORY_REPLY));
            dlt.subscribe(List.of(Topics.INVENTORY_COMMAND + ".DLT"));

            // 한 파티션에 몰리도록 같은 키 대신 주문마다 키를 두되 한꺼번에 보낸다. 가운데에 orderId 없는 커맨드
            // 주문마다 trace 가 다르다 (trace id = 주문 id 의 16진수)
            Map<String, String> traceIdOf = new HashMap<>();
            for (int i = 0; i < 20; i++) {
                UUID order = UUID.randomUUID();
                orders.add(order);
                String traceId = order.toString().replace("-", "");
                traceIdOf.put(order.toString(), traceId);
                send(order.toString(), ReserveStock.TYPE,
                        json.writeValueAsString(new ReserveStock(order, List.of(new ReserveStock.Line(product, 1)))),
                        "00-" + traceId + "-00f067aa0ba902b7-01");
                if (i == 9) {
                    send(poisonKey.toString(), ReserveStock.TYPE, "{\"lines\":[]}", null);
                }
            }

            Map<String, String> replyType = new HashMap<>();
            Map<String, String> replyTrace = new HashMap<>();
            await().atMost(Duration.ofSeconds(60)).until(() -> {
                replies.poll(Duration.ofMillis(200)).forEach(r -> {
                    if (orders.contains(UUID.fromString(r.key()))) {
                        replyType.merge(r.key(), header(r, MessageHeaders.TYPE), (x, y) -> x + "," + y);
                        replyTrace.put(r.key(), header(r, "traceparent"));
                    }
                });
                return replyType.size() == orders.size();
            });
            // 묶음으로 처리돼도 응답은 그 커맨드의 trace 를 잇는다 (묶음 첫 주문의 trace 로 섞이지 않는다, ADR 0013)
            traceIdOf.forEach((order, traceId) -> assertThat(replyTrace.get(order)).as("주문 %s 응답의 trace", order)
                    .startsWith("00-" + traceId + "-"));
            assertThat(replyType.values()).as("주문마다 응답 하나")
                    .allMatch(t -> t.equals(StockReserved.TYPE) || t.equals(StockReservationFailed.TYPE));
            assertThat(replyType.values().stream().filter(StockReserved.TYPE::equals)).hasSize(10);
            assertThat(jdbc.queryForObject("select available from stocks where product_id = ?", Long.class, product))
                    .isZero();
            assertThat(jdbc.queryForObject("select reserved from stocks where product_id = ?", Long.class, product))
                    .isEqualTo(10);
            // 품절 전환은 한 번 (version 1 → 2)
            assertThat(jdbc.queryForObject("select availability_version from stocks where product_id = ?", Long.class,
                    product)).isEqualTo(2);

            List<ConsumerRecord<String, String>> dead = new ArrayList<>();
            await().atMost(Duration.ofSeconds(30)).until(() -> {
                dlt.poll(Duration.ofMillis(200)).forEach(dead::add);
                return dead.stream().anyMatch(r -> poisonKey.toString().equals(r.key()));
            });
            assertThat(dead.stream().filter(r -> orders.contains(safeUuid(r.key())))).as("정상 커맨드는 DLT 로 가지 않는다")
                    .isEmpty();
            // DLT 의 실패 원인은 묶음 위치 예외가 아니라 리스너가 던진 원래 예외 (scripts/dlt.sh 에 보이는 값)
            ConsumerRecord<String, String> poison = dead.stream().filter(r -> poisonKey.toString().equals(r.key()))
                    .findFirst().orElseThrow();
            assertThat(header(poison, "kafka_dlt-exception-cause-fqcn"))
                    .isEqualTo(NonRetryableMessageException.class.getName());
        }
    }

    private void send(String key, String type, String value, String traceparent) {
        ProducerRecord<String, String> record = new ProducerRecord<>(Topics.INVENTORY_COMMAND, key, value);
        record.headers().add(MessageHeaders.ID, UUID.randomUUID().toString().getBytes(StandardCharsets.UTF_8));
        record.headers().add(MessageHeaders.TYPE, type.getBytes(StandardCharsets.UTF_8));
        if (traceparent != null) {
            record.headers().add("traceparent", traceparent.getBytes(StandardCharsets.UTF_8));
        }
        sendWithin(traceparent, () -> kafkaTemplate.send(record));
    }

    /**
     * 그 trace 를 현재 문맥으로 두고 보낸다. 테스트에도 OpenTelemetry agent 가 붙어 있어(ADR 0029) 보낼 때의 현재 문맥으로
     * 헤더 traceparent 를 다시 쓴다. outbox relay 가 저장한 문맥을 현재로 두고 보내는 것과 같다
     */
    private static void sendWithin(String traceparent, Runnable send) {
        if (traceparent == null) {
            send.run();
            return;
        }
        String[] p = traceparent.split("-");
        var parent = io.opentelemetry.api.trace.SpanContext.createFromRemoteParent(p[1], p[2],
                io.opentelemetry.api.trace.TraceFlags.getSampled(), io.opentelemetry.api.trace.TraceState.getDefault());
        try (var ignored = io.opentelemetry.context.Context.root()
                .with(io.opentelemetry.api.trace.Span.wrap(parent)).makeCurrent()) {
            send.run();
        }
    }

    private static String header(ConsumerRecord<?, ?> record, String name) {
        var h = record.headers().lastHeader(name);
        return h == null ? null : new String(h.value(), StandardCharsets.UTF_8);
    }

    private static UUID safeUuid(String key) {
        try {
            return UUID.fromString(key);
        } catch (RuntimeException e) {
            return null;
        }
    }
}
