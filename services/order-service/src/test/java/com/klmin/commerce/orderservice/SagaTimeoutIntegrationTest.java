package com.klmin.commerce.orderservice;

import com.klmin.commerce.contract.MessageHeaders;
import com.klmin.commerce.contract.Topics;
import com.klmin.commerce.contract.inventory.ReleaseStock;
import com.klmin.commerce.contract.inventory.ReserveStock;
import com.klmin.commerce.contract.inventory.StockReleased;
import com.klmin.commerce.contract.inventory.StockReserved;
import com.klmin.commerce.contract.order.OrderCancelled;
import com.klmin.commerce.contract.payment.Pay;
import com.klmin.commerce.orderservice.order.application.port.in.GetOrderQuery;
import com.klmin.commerce.orderservice.order.application.port.in.GetOrderSagaUseCase;
import com.klmin.commerce.orderservice.order.application.port.in.GetOrderUseCase;
import com.klmin.commerce.orderservice.order.application.port.in.PlaceOrderCommand;
import com.klmin.commerce.orderservice.order.application.port.in.PlaceOrderUseCase;
import com.klmin.commerce.orderservice.order.application.port.in.SubmitPaymentCommand;
import com.klmin.commerce.orderservice.order.application.port.in.SubmitPaymentUseCase;
import com.klmin.commerce.orderservice.order.domain.Order;
import com.klmin.commerce.orderservice.order.domain.OrderSaga;
import com.klmin.commerce.orderservice.order.domain.OrderStatus;
import com.klmin.commerce.orderservice.order.domain.PaymentConflictException;
import com.klmin.commerce.orderservice.order.domain.SagaEventType;
import com.klmin.commerce.orderservice.order.domain.SagaHistoryEntry;
import com.klmin.commerce.orderservice.order.domain.SagaState;
import io.opentelemetry.api.GlobalOpenTelemetry;
import io.opentelemetry.api.trace.Span;
import io.opentelemetry.context.Scope;
import org.apache.kafka.clients.consumer.Consumer;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.kafka.core.ConsumerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.testcontainers.junit.jupiter.Testcontainers;
import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static com.klmin.commerce.orderservice.TestProductIds.pid;
import static com.klmin.commerce.orderservice.TestUserIds.uid;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;

/**
 * 멈춘 Saga 정리 통합 테스트 (ADR 0007). 단계 타임아웃을 짧게 두고, 참여 서비스 역할의 테스트가 응답하지 않을 때
 * 커맨드가 다시 나가는지, 끝내 응답이 없으면 역순 보상하는지를 실제 DB·Kafka 로 확인한다.
 */
@SpringBootTest(properties = {
        "saga.timeout.step-timeout=2s",
        "saga.timeout.max-resends=1",
        "saga.timeout.awaiting-payment=8s",
        "saga.timeout.scan-interval=500ms"
})
@Import({TestcontainersConfiguration.class, StubProductCatalogConfiguration.class})
@Testcontainers(disabledWithoutDocker = true)
class SagaTimeoutIntegrationTest {

    @Autowired
    PlaceOrderUseCase placeOrderUseCase;

    @Autowired
    GetOrderUseCase getOrderUseCase;

    @Autowired
    GetOrderSagaUseCase getOrderSagaUseCase;

    @Autowired
    SubmitPaymentUseCase submitPaymentUseCase;

    @Autowired
    ConsumerFactory<String, String> consumerFactory;

    // 테스트에서 참여 서비스 역할로 응답을 보낼 때만 쓴다
    @Autowired
    KafkaTemplate<String, String> kafkaTemplate;

    @Autowired
    JsonMapper json;

    private Consumer<String, String> consumer;
    private final List<ConsumerRecord<String, String>> received = new ArrayList<>();

    @BeforeEach
    void subscribe() {
        consumer = consumerFactory.createConsumer("test-" + UUID.randomUUID(), "test");
        consumer.subscribe(List.of(Topics.INVENTORY_COMMAND, Topics.PAYMENT_COMMAND, Topics.ORDER_EVENTS));
    }

    @AfterEach
    void close() {
        consumer.close();
    }

    private Order place(UUID userId) {
        return placeOrderUseCase.placeOrder(new PlaceOrderCommand(userId, List.of(
                new PlaceOrderCommand.Line(pid(10), 1, 1_000L)), 0L)).order();
    }

    @Test
    void noReply_resendsReserveStock_thenReleasesStock_andCancelsOrder() {
        Order order = place(uid(21));

        // 처음 + 재전송 1번. 재전송은 새 메시지 id 라 참여 서비스가 처리 기록으로 건너뛰지 않는다
        awaitCount(order, ReserveStock.TYPE, 2);
        assertThat(messageIds(order, ReserveStock.TYPE)).doesNotHaveDuplicates();

        // 그래도 응답이 없으면 예약됐다고 보고 해제한다
        awaitCount(order, ReleaseStock.TYPE, 1);
        reply(order, Topics.INVENTORY_REPLY, StockReleased.TYPE, new StockReleased(order.id()));

        awaitCount(order, OrderCancelled.TYPE, 1);
        awaitStatus(order, OrderStatus.CANCELLED);
        OrderSaga saga = getOrderSagaUseCase.getSaga(new GetOrderQuery(order.id(), order.userId().value()));
        assertThat(saga.history()).extracting(SagaHistoryEntry::event).containsExactly(
                OrderSaga.STARTED, OrderSaga.TIMEOUT_RESEND, OrderSaga.TIMEOUT_GIVE_UP,
                SagaEventType.STOCK_RELEASED.name());
        assertThat(saga.history()).extracting(SagaHistoryEntry::state).containsExactly(
                SagaState.RESERVING_STOCK, SagaState.RESERVING_STOCK, SagaState.RELEASING_STOCK, SagaState.CANCELLED);
        assertThat(getOrderUseCase.getOrder(new GetOrderQuery(order.id(), order.userId().value())).cancelReason())
                .isEqualTo("timeout: no reply in RESERVING_STOCK after 1 resends");
    }

    @Test
    void replyToResentCommand_continuesSaga() {
        Order order = place(uid(22));
        awaitCount(order, ReserveStock.TYPE, 2);

        // 참여 서비스가 복구되어 재전송된 커맨드에 응답했다
        reply(order, Topics.INVENTORY_REPLY, StockReserved.TYPE, new StockReserved(order.id()));

        // 다음은 결제 인증 대기 (ADR 0043). 받으면 결제로 간다
        awaitSagaState(order, SagaState.AWAITING_PAYMENT);
        submitPayment(order);
        awaitCount(order, Pay.TYPE, 1);
        assertThat(getOrderSagaUseCase.getSaga(new GetOrderQuery(order.id(), order.userId().value())).state())
                .isEqualTo(SagaState.PAYING);
        assertThat(count(order, ReleaseStock.TYPE)).isZero();
    }

    // ADR 0043: 결제 인증 대기는 stepTimeout 으로 재전송·포기하지 않고, awaiting-payment 가 지나면 결제 취소 없이 역순 보상한다
    @Test
    void noPaymentSubmitted_waitsAwaitingPayment_thenReleasesStock_andRejectsLateSubmit() {
        Order order = place(uid(24));
        awaitCount(order, ReserveStock.TYPE, 1);
        reply(order, Topics.INVENTORY_REPLY, StockReserved.TYPE, new StockReserved(order.id()));
        awaitSagaState(order, SagaState.AWAITING_PAYMENT);

        // stepTimeout(2s) 을 몇 번 지나도 그대로 기다린다
        await().during(Duration.ofSeconds(4)).atMost(Duration.ofSeconds(6)).until(() -> {
            consumer.poll(Duration.ofMillis(200)).forEach(received::add);
            return count(order, ReleaseStock.TYPE) == 0 && count(order, Pay.TYPE) == 0
                    && saga(order).state() == SagaState.AWAITING_PAYMENT;
        });

        awaitCount(order, ReleaseStock.TYPE, 1);
        assertThat(count(order, Pay.TYPE)).isZero();
        assertThat(saga(order).history()).extracting(SagaHistoryEntry::event)
                .contains(OrderSaga.PAYMENT_WAIT_EXPIRED).doesNotContain(OrderSaga.TIMEOUT_GIVE_UP);
        assertThatThrownBy(() -> submitPayment(order))
                .isInstanceOfSatisfying(PaymentConflictException.class,
                        e -> assertThat(e.code()).isEqualTo(PaymentConflictException.Code.NOT_AWAITING_PAYMENT));

        reply(order, Topics.INVENTORY_REPLY, StockReleased.TYPE, new StockReleased(order.id()));
        awaitStatus(order, OrderStatus.CANCELLED);
        assertThat(getOrderUseCase.getOrder(new GetOrderQuery(order.id(), order.userId().value())).cancelReason())
                .isEqualTo("timeout: no payment in AWAITING_PAYMENT for 8s");
        assertThat(count(order, Pay.TYPE)).isZero();
    }

    private OrderSaga saga(Order order) {
        return getOrderSagaUseCase.getSaga(new GetOrderQuery(order.id(), order.userId().value()));
    }

    private void submitPayment(Order order) {
        submitPaymentUseCase.submitPayment(new SubmitPaymentCommand(order.id(), order.userId().value(),
                "pk-" + order.id(), order.paidAmount().value()));
    }

    private void awaitSagaState(Order order, SagaState expected) {
        await().atMost(Duration.ofSeconds(30)).untilAsserted(() -> assertThat(saga(order).state()).isEqualTo(expected));
    }

    // ADR 0022: 재전송은 문맥 없는 주기 작업에서 나가지만, Saga 행에 저장한 문맥을 이어 주문 요청과 같은 trace 에 남는다
    @Test
    void resentCommand_staysInTheOrderRequestTrace() {
        // 테스트도 OpenTelemetry agent 를 붙여 돈다 (commerce.boot-app-conventions). 요청 span 을 하나 열고 주문한다
        Span request = GlobalOpenTelemetry.getTracer("test").spanBuilder("test order request").startSpan();
        assertThat(request.getSpanContext().isValid()).as("agent 가 붙어 있다").isTrue();
        Order order;
        try (Scope ignored = request.makeCurrent()) {
            order = place(uid(23));
        } finally {
            request.end();
        }

        awaitCount(order, ReserveStock.TYPE, 2);

        List<String> traceparents = records(order, ReserveStock.TYPE).stream()
                .map(r -> header(r, "traceparent")).toList();
        String traceId = request.getSpanContext().getTraceId();
        // 처음 커맨드도 재전송도 같은 trace. relay 가 넣은 시점의 문맥으로 보내므로 헤더는 그 trace 의 보내는 span 이다
        assertThat(traceparents).allSatisfy(tp -> assertThat(tp).startsWith("00-" + traceId + "-"));
        assertThat(traceparents.get(0)).as("커맨드마다 다른 span").isNotEqualTo(traceparents.get(1));
    }

    private void awaitCount(Order order, String type, int expected) {
        await().atMost(Duration.ofSeconds(30)).until(() -> {
            consumer.poll(Duration.ofMillis(200)).forEach(received::add);
            return count(order, type) >= expected;
        });
    }

    private long count(Order order, String type) {
        return records(order, type).size();
    }

    private List<String> messageIds(Order order, String type) {
        return records(order, type).stream().map(r -> header(r, MessageHeaders.ID)).toList();
    }

    private List<ConsumerRecord<String, String>> records(Order order, String type) {
        return received.stream()
                .filter(r -> order.id().toString().equals(r.key()) && type.equals(header(r, MessageHeaders.TYPE)))
                .toList();
    }

    private void reply(Order order, String topic, String type, Object payload) {
        ProducerRecord<String, String> record =
                new ProducerRecord<>(topic, order.id().toString(), json.writeValueAsString(payload));
        record.headers().add(MessageHeaders.ID, UUID.randomUUID().toString().getBytes(StandardCharsets.UTF_8));
        record.headers().add(MessageHeaders.TYPE, type.getBytes(StandardCharsets.UTF_8));
        kafkaTemplate.send(record).join();
    }

    private void awaitStatus(Order order, OrderStatus expected) {
        await().atMost(Duration.ofSeconds(30)).untilAsserted(() ->
                assertThat(getOrderUseCase.getOrder(new GetOrderQuery(order.id(), order.userId().value())).status())
                        .isEqualTo(expected));
    }

    private static String header(ConsumerRecord<?, ?> record, String name) {
        var header = record.headers().lastHeader(name);
        return header == null || header.value() == null ? null : new String(header.value(), StandardCharsets.UTF_8);
    }
}
