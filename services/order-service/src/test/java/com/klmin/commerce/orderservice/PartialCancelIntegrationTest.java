package com.klmin.commerce.orderservice;

import com.klmin.commerce.contract.MessageHeaders;
import com.klmin.commerce.contract.Topics;
import com.klmin.commerce.contract.inventory.ReserveStock;
import com.klmin.commerce.contract.inventory.ReturnStockLines;
import com.klmin.commerce.contract.inventory.StockLinesReturned;
import com.klmin.commerce.contract.inventory.StockReserved;
import com.klmin.commerce.contract.order.OrderCancelled;
import com.klmin.commerce.contract.order.OrderCompleted;
import com.klmin.commerce.contract.order.OrderPartiallyCancelled;
import com.klmin.commerce.contract.payment.Pay;
import com.klmin.commerce.contract.payment.PaymentApproved;
import com.klmin.commerce.contract.payment.PaymentPartiallyRefunded;
import com.klmin.commerce.contract.payment.RefundPaymentPartially;
import com.klmin.commerce.contract.point.PointPartiallyRefunded;
import com.klmin.commerce.contract.point.PointUsed;
import com.klmin.commerce.contract.point.RefundPointPartially;
import com.klmin.commerce.contract.point.UsePoint;
import com.klmin.commerce.orderservice.order.application.port.in.CancelOrderCommand;
import com.klmin.commerce.orderservice.order.application.port.in.CancelOrderUseCase;
import com.klmin.commerce.orderservice.order.application.port.in.GetOrderQuery;
import com.klmin.commerce.orderservice.order.application.port.in.GetOrderSagaUseCase;
import com.klmin.commerce.orderservice.order.application.port.in.GetOrderUseCase;
import com.klmin.commerce.orderservice.order.application.port.in.PlaceOrderCommand;
import com.klmin.commerce.orderservice.order.application.port.in.PlaceOrderUseCase;
import com.klmin.commerce.orderservice.order.application.port.in.RequestPartialCancelCommand;
import com.klmin.commerce.orderservice.order.application.port.in.RequestPartialCancelUseCase;
import com.klmin.commerce.orderservice.order.application.port.in.SubmitPaymentCommand;
import com.klmin.commerce.orderservice.order.application.port.in.SubmitPaymentUseCase;
import com.klmin.commerce.orderservice.order.domain.Order;
import com.klmin.commerce.orderservice.order.domain.OrderCancellation;
import com.klmin.commerce.orderservice.order.domain.OrderLine;
import com.klmin.commerce.orderservice.order.domain.OrderStatus;
import com.klmin.commerce.orderservice.order.domain.SagaState;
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

import javax.sql.DataSource;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static com.klmin.commerce.orderservice.TestProductIds.pid;
import static com.klmin.commerce.orderservice.TestUserIds.uid;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

/**
 * 부분 취소·반품 시나리오 (ADR 0024, 시나리오 21). 참여 서비스 역할은 테스트가 한다.
 * 완료 → 한 줄 부분 취소(같은 요청 두 번, 중복 응답) → 나머지 전체 취소(늦게 온 앞 취소의 응답은 무시) → OrderCancelled 만.
 * 취소 건·줄 표시·Saga 처리 중 취소 건이 DB 에 저장되고 다시 읽히는 것까지 본다.
 */
@SpringBootTest
@Import({TestcontainersConfiguration.class, StubProductCatalogConfiguration.class})
@Testcontainers(disabledWithoutDocker = true)
class PartialCancelIntegrationTest {

    @Autowired
    PlaceOrderUseCase placeOrderUseCase;

    @Autowired
    GetOrderUseCase getOrderUseCase;

    @Autowired
    GetOrderSagaUseCase getOrderSagaUseCase;

    @Autowired
    RequestPartialCancelUseCase partialCancelUseCase;

    @Autowired
    CancelOrderUseCase cancelOrderUseCase;

    @Autowired
    SubmitPaymentUseCase submitPaymentUseCase;

    @Autowired
    ConsumerFactory<String, String> consumerFactory;

    // 참여 서비스 역할로 응답을 보낼 때만 쓴다 (서비스 코드는 outbox 만 사용)
    @Autowired
    KafkaTemplate<String, String> kafkaTemplate;

    @Autowired
    JsonMapper json;

    @Autowired
    DataSource dataSource;

    private Consumer<String, String> consumer;
    private final List<ConsumerRecord<String, String>> received = new ArrayList<>();

    @BeforeEach
    void subscribe() {
        consumer = consumerFactory.createConsumer("test-" + UUID.randomUUID(), "test");
        consumer.subscribe(List.of(Topics.INVENTORY_COMMAND, Topics.POINT_COMMAND, Topics.PAYMENT_COMMAND,
                Topics.ORDER_EVENTS));
    }

    @AfterEach
    void close() {
        consumer.close();
    }

    @Test
    void partialThenRest_refundsCashFirst_returnsStockPerLine_andEndsWithOrderCancelledOnly() {
        // 합계 3,000 (2,000 + 1,000), 포인트 500, 결제 2,500
        UUID userId = uid(21);
        Order order = placeOrderUseCase.placeOrder(new PlaceOrderCommand(userId, List.of(
                new PlaceOrderCommand.Line(pid(10), 2, 1_000L),
                new PlaceOrderCommand.Line(pid(11), 1, 1_000L)), 500L)).order();
        complete(order);

        // 1) 한 줄 취소 1,000: 현금으로 전부. 같은 요청을 다시 보내면 같은 취소 건
        UUID c1 = partialCancelUseCase.requestPartialCancel(
                new RequestPartialCancelCommand(order.id(), userId, List.of(pid(11)), "사이즈")).cancellationId();
        assertThat(partialCancelUseCase.requestPartialCancel(
                new RequestPartialCancelCommand(order.id(), userId, List.of(pid(11)), "사이즈")).cancellationId())
                .isEqualTo(c1);
        RefundPaymentPartially refund1 = expect(order, Topics.PAYMENT_COMMAND, RefundPaymentPartially.TYPE,
                RefundPaymentPartially.class, c1);
        assertThat(refund1.amount()).isEqualTo(1_000L);
        reply(order, Topics.PAYMENT_REPLY, PaymentPartiallyRefunded.TYPE, new PaymentPartiallyRefunded(order.id(), c1));
        // 포인트 환불이 0 이라 바로 재고
        ReturnStockLines return1 = expect(order, Topics.INVENTORY_COMMAND, ReturnStockLines.TYPE,
                ReturnStockLines.class, c1);
        assertThat(return1.productIds()).containsExactly(pid(11));
        reply(order, Topics.INVENTORY_REPLY, StockLinesReturned.TYPE, new StockLinesReturned(order.id(), c1));
        reply(order, Topics.INVENTORY_REPLY, StockLinesReturned.TYPE, new StockLinesReturned(order.id(), c1));

        OrderPartiallyCancelled partial = expect(order, Topics.ORDER_EVENTS, OrderPartiallyCancelled.TYPE,
                OrderPartiallyCancelled.class, c1);
        assertThat(partial.productIds()).containsExactly(pid(11));
        assertThat(partial.refundAmount()).isEqualTo(1_000L);
        assertThat(partial.refundPoint()).isZero();
        await().atMost(Duration.ofSeconds(30)).untilAsserted(() -> {
            Order current = getOrder(order);
            assertThat(current.status()).isEqualTo(OrderStatus.COMPLETED);
            assertThat(current.cancellation(c1).orElseThrow().status()).isEqualTo(OrderCancellation.Status.COMPLETED);
            assertThat(current.lines()).extracting(OrderLine::cancellationId).containsExactly(null, c1);
        });
        assertThat(saga(order)).isEqualTo(SagaState.COMPLETED);

        // 2) 나머지 전체 취소 2,000: 남은 현금 1,500 + 포인트 500
        assertThat(cancelOrderUseCase.cancelOrder(new CancelOrderCommand(order.id(), userId)).inProgress()).isTrue();
        UUID c2 = getOrder(order).cancellationInProgress().orElseThrow().id();
        RefundPaymentPartially refund2 = expect(order, Topics.PAYMENT_COMMAND, RefundPaymentPartially.TYPE,
                RefundPaymentPartially.class, c2);
        assertThat(refund2.amount()).isEqualTo(1_500L);

        // 늦게 온 앞 취소 건의 응답은 지금 취소 건을 진행시키지 않는다
        reply(order, Topics.PAYMENT_REPLY, PaymentPartiallyRefunded.TYPE, new PaymentPartiallyRefunded(order.id(), c1));
        await().during(Duration.ofSeconds(2)).atMost(Duration.ofSeconds(5)).until(() -> {
            poll();
            return count(order, RefundPointPartially.TYPE) == 0 && saga(order) == SagaState.PARTIAL_REFUNDING_PAYMENT;
        });

        reply(order, Topics.PAYMENT_REPLY, PaymentPartiallyRefunded.TYPE, new PaymentPartiallyRefunded(order.id(), c2));
        RefundPointPartially point2 = expect(order, Topics.POINT_COMMAND, RefundPointPartially.TYPE,
                RefundPointPartially.class, c2);
        assertThat(point2.amount()).isEqualTo(500L);
        reply(order, Topics.POINT_REPLY, PointPartiallyRefunded.TYPE, new PointPartiallyRefunded(order.id(), c2));
        ReturnStockLines return2 = expect(order, Topics.INVENTORY_COMMAND, ReturnStockLines.TYPE,
                ReturnStockLines.class, c2);
        assertThat(return2.productIds()).containsExactly(pid(10));
        reply(order, Topics.INVENTORY_REPLY, StockLinesReturned.TYPE, new StockLinesReturned(order.id(), c2));

        OrderCancelled cancelled = expect(order, Topics.ORDER_EVENTS, OrderCancelled.TYPE, OrderCancelled.class, null);
        assertThat(cancelled.afterCompletion()).isTrue();
        await().atMost(Duration.ofSeconds(30)).untilAsserted(() ->
                assertThat(getOrder(order).status()).isEqualTo(OrderStatus.CANCELLED));
        assertThat(saga(order)).isEqualTo(SagaState.CANCELLED);
        // 마지막 취소는 OrderCancelled 만 낸다 (부분 취소 이벤트는 첫 취소 건의 하나뿐)
        await().during(Duration.ofSeconds(1)).atMost(Duration.ofSeconds(3)).until(() -> {
            poll();
            return count(order, OrderPartiallyCancelled.TYPE) == 1;
        });

        // 환불 합 = 결제 금액·사용 포인트
        List<long[]> refunds = JdbcClient.create(dataSource)
                .sql("select refund_amount, refund_point from order_cancellations where order_id = ? and status = 'COMPLETED' order by created_at")
                .param(order.id())
                .query((rs, n) -> new long[]{rs.getLong(1), rs.getLong(2)})
                .list();
        assertThat(refunds).hasSize(2);
        assertThat(refunds.stream().mapToLong(r -> r[0]).sum()).isEqualTo(2_500L);
        assertThat(refunds.stream().mapToLong(r -> r[1]).sum()).isEqualTo(500L);
    }

    private void complete(Order order) {
        expect(order, Topics.INVENTORY_COMMAND, ReserveStock.TYPE, ReserveStock.class, null);
        reply(order, Topics.INVENTORY_REPLY, StockReserved.TYPE, new StockReserved(order.id()));
        expect(order, Topics.POINT_COMMAND, UsePoint.TYPE, UsePoint.class, null);
        reply(order, Topics.POINT_REPLY, PointUsed.TYPE, new PointUsed(order.id()));
        // 결제 인증을 받아야 결제한다 (ADR 0043)
        await().atMost(Duration.ofSeconds(30)).until(() -> saga(order) == SagaState.AWAITING_PAYMENT);
        submitPaymentUseCase.submitPayment(new SubmitPaymentCommand(order.id(), order.userId().value(),
                "pk-" + order.id(), order.paidAmount().value()));
        expect(order, Topics.PAYMENT_COMMAND, Pay.TYPE, Pay.class, null);
        reply(order, Topics.PAYMENT_REPLY, PaymentApproved.TYPE, new PaymentApproved(order.id(), UUID.randomUUID()));
        expect(order, Topics.ORDER_EVENTS, OrderCompleted.TYPE, OrderCompleted.class, null);
        await().atMost(Duration.ofSeconds(30)).untilAsserted(() ->
                assertThat(getOrder(order).status()).isEqualTo(OrderStatus.COMPLETED));
    }

    private Order getOrder(Order order) {
        return getOrderUseCase.getOrder(new GetOrderQuery(order.id(), order.userId().value()));
    }

    private SagaState saga(Order order) {
        return getOrderSagaUseCase.getSaga(new GetOrderQuery(order.id(), order.userId().value())).state();
    }

    /** cancellationId 가 있으면 본문에 그 취소 건 id 가 든 메시지만 */
    private <T> T expect(Order order, String topic, String type, Class<T> payloadType, UUID cancellationId) {
        await().atMost(Duration.ofSeconds(30)).until(() -> {
            poll();
            return find(order, topic, type, cancellationId) != null;
        });
        return json.readValue(find(order, topic, type, cancellationId).value(), payloadType);
    }

    private void poll() {
        consumer.poll(Duration.ofMillis(200)).forEach(received::add);
    }

    private ConsumerRecord<String, String> find(Order order, String topic, String type, UUID cancellationId) {
        return received.stream()
                .filter(r -> order.id().toString().equals(r.key()) && topic.equals(r.topic())
                        && type.equals(header(r, MessageHeaders.TYPE))
                        && (cancellationId == null || r.value().contains(cancellationId.toString())))
                .findFirst()
                .orElse(null);
    }

    private long count(Order order, String type) {
        return received.stream()
                .filter(r -> order.id().toString().equals(r.key()) && type.equals(header(r, MessageHeaders.TYPE)))
                .count();
    }

    private void reply(Order order, String topic, String type, Object payload) {
        ProducerRecord<String, String> record =
                new ProducerRecord<>(topic, order.id().toString(), json.writeValueAsString(payload));
        record.headers().add(MessageHeaders.ID, UUID.randomUUID().toString().getBytes(StandardCharsets.UTF_8));
        record.headers().add(MessageHeaders.TYPE, type.getBytes(StandardCharsets.UTF_8));
        kafkaTemplate.send(record).join();
    }

    private static String header(ConsumerRecord<?, ?> record, String name) {
        var header = record.headers().lastHeader(name);
        return header == null || header.value() == null ? null : new String(header.value(), StandardCharsets.UTF_8);
    }
}
