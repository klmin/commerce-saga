package com.klmin.commerce.orderservice;

import com.klmin.commerce.contract.MessageHeaders;
import com.klmin.commerce.contract.Topics;
import com.klmin.commerce.contract.payment.RefundCompleted;
import com.klmin.commerce.contract.payment.RefundFailed;
import com.klmin.commerce.contract.payment.RefundStarted;
import com.klmin.commerce.orderservice.order.application.port.in.GetOrderQuery;
import com.klmin.commerce.orderservice.order.application.port.in.GetOrderRefundsUseCase;
import com.klmin.commerce.orderservice.order.application.port.in.OrderRefundResult;
import com.klmin.commerce.orderservice.order.application.port.in.PlaceOrderCommand;
import com.klmin.commerce.orderservice.order.application.port.in.PlaceOrderUseCase;
import com.klmin.commerce.orderservice.order.application.port.in.RecordRefundCommand;
import com.klmin.commerce.orderservice.order.application.port.in.RecordRefundUseCase;
import com.klmin.commerce.orderservice.order.domain.RefundStatus;
import com.github.f4b6a3.uuid.UuidCreator;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.kafka.core.KafkaTemplate;
import org.testcontainers.junit.jupiter.Testcontainers;
import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.UUID;

import static com.klmin.commerce.orderservice.TestProductIds.pid;
import static com.klmin.commerce.orderservice.TestUserIds.uid;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.awaitility.Awaitility.await;

/** payment.events → order_refunds → 주문의 환불 목록 (ADR 0045). 결제 서비스 역할은 테스트가 한다 */
@SpringBootTest
@Import({TestcontainersConfiguration.class, StubProductCatalogConfiguration.class})
@Testcontainers(disabledWithoutDocker = true)
class OrderRefundIntegrationTest {

    private static final UUID USER = uid(45);

    @Autowired
    PlaceOrderUseCase placeOrderUseCase;

    @Autowired
    RecordRefundUseCase recordRefundUseCase;

    @Autowired
    GetOrderRefundsUseCase getOrderRefundsUseCase;

    // 결제 서비스 역할로 이벤트를 보낼 때만 쓴다 (서비스 코드는 outbox 만 사용)
    @Autowired
    KafkaTemplate<String, String> kafkaTemplate;

    @Autowired
    JsonMapper json;

    @Autowired
    JdbcClient jdbc;

    private UUID orderId;

    @BeforeEach
    void placeOrder() {
        orderId = placeOrderUseCase.placeOrder(new PlaceOrderCommand(USER,
                List.of(new PlaceOrderCommand.Line(pid(10), 2, 1_000L)), 0L)).order().id();
    }

    @Test
    void events_moveRefundThroughFailureAndRetryToRefunded() {
        send(RefundStarted.TYPE, new RefundStarted(orderId, null, 2_000L));
        awaitStatus(RefundStatus.PENDING);
        send(RefundFailed.TYPE, new RefundFailed(orderId, null, 2_000L, "취소할 수 없는 결제"));
        awaitStatus(RefundStatus.FAILED);
        assertThat(jdbc.sql("select reason from order_refunds where order_id = ?").param(orderId)
                .query(String.class).single()).isEqualTo("취소할 수 없는 결제");
        send(RefundStarted.TYPE, new RefundStarted(orderId, null, 2_000L));
        awaitStatus(RefundStatus.PENDING);
        send(RefundCompleted.TYPE, new RefundCompleted(orderId, null, 2_000L));
        awaitStatus(RefundStatus.REFUNDED);

        assertThat(refunds(USER)).singleElement().satisfies(r -> {
            assertThat(r.cancellationId()).isNull();
            assertThat(r.amount()).isEqualTo(2_000L);
        });
    }

    @Test
    void refundsAreKeptPerCancellation_andHiddenFromOthers() {
        UUID first = UuidCreator.getTimeOrderedEpoch();
        UUID second = UuidCreator.getTimeOrderedEpoch();
        record(UUID.randomUUID(), first, RefundStatus.REFUNDED);
        record(UUID.randomUUID(), second, RefundStatus.PENDING);

        assertThat(refunds(USER)).extracting(OrderRefundResult::cancellationId, OrderRefundResult::status)
                .containsExactly(tuple(first, RefundStatus.REFUNDED), tuple(second, RefundStatus.PENDING));
        assertThat(refunds(uid(46))).isEmpty();
    }

    // DLT 재처리로 앞 이벤트가 늦게 와도 끝난 환불은 되돌아가지 않는다
    @Test
    void refundedIsFinal() {
        record(UUID.randomUUID(), null, RefundStatus.REFUNDED);
        record(UUID.randomUUID(), null, RefundStatus.PENDING);
        record(UUID.randomUUID(), null, RefundStatus.FAILED);

        assertThat(refunds(USER)).extracting(OrderRefundResult::status).containsExactly(RefundStatus.REFUNDED);
    }

    @Test
    void redeliveredMessage_isAppliedOnce() {
        UUID failed = UUID.randomUUID();
        record(failed, null, RefundStatus.FAILED);
        record(UUID.randomUUID(), null, RefundStatus.PENDING);
        record(failed, null, RefundStatus.FAILED);

        assertThat(refunds(USER)).extracting(OrderRefundResult::status).containsExactly(RefundStatus.PENDING);
    }

    private void record(UUID messageId, UUID cancellationId, RefundStatus status) {
        recordRefundUseCase.record(messageId, new RecordRefundCommand(orderId, cancellationId, 2_000L, status, null));
    }

    private List<OrderRefundResult> refunds(UUID userId) {
        return getOrderRefundsUseCase.getRefunds(new GetOrderQuery(orderId, userId));
    }

    private void awaitStatus(RefundStatus status) {
        await().atMost(Duration.ofSeconds(30)).untilAsserted(() ->
                assertThat(refunds(USER)).extracting(OrderRefundResult::status).containsExactly(status));
    }

    private void send(String type, Object event) {
        ProducerRecord<String, String> record =
                new ProducerRecord<>(Topics.PAYMENT_EVENTS, orderId.toString(), json.writeValueAsString(event));
        record.headers().add(MessageHeaders.ID, UUID.randomUUID().toString().getBytes(StandardCharsets.UTF_8));
        record.headers().add(MessageHeaders.TYPE, type.getBytes(StandardCharsets.UTF_8));
        kafkaTemplate.send(record).join();
    }
}
