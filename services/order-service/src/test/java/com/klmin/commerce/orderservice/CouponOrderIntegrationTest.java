package com.klmin.commerce.orderservice;

import com.klmin.commerce.contract.MessageHeaders;
import com.klmin.commerce.contract.Topics;
import com.klmin.commerce.contract.coupon.CouponRestored;
import com.klmin.commerce.contract.coupon.CouponUseFailed;
import com.klmin.commerce.contract.coupon.CouponUsed;
import com.klmin.commerce.contract.coupon.RestoreCoupon;
import com.klmin.commerce.contract.coupon.UseCoupon;
import com.klmin.commerce.contract.inventory.ReleaseStock;
import com.klmin.commerce.contract.inventory.ReserveStock;
import com.klmin.commerce.contract.inventory.ReturnStockLines;
import com.klmin.commerce.contract.inventory.StockLinesReturned;
import com.klmin.commerce.contract.inventory.StockReleased;
import com.klmin.commerce.contract.inventory.StockReserved;
import com.klmin.commerce.contract.order.OrderCancelled;
import com.klmin.commerce.contract.order.OrderCompleted;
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
import com.klmin.commerce.orderservice.order.application.port.in.ListMyOrdersQuery;
import com.klmin.commerce.orderservice.order.application.port.in.ListMyOrdersUseCase;
import com.klmin.commerce.orderservice.order.application.port.in.PlaceOrderCommand;
import com.klmin.commerce.orderservice.order.application.port.in.PlaceOrderUseCase;
import com.klmin.commerce.orderservice.order.application.port.in.RequestPartialCancelCommand;
import com.klmin.commerce.orderservice.order.application.port.in.RequestPartialCancelUseCase;
import com.klmin.commerce.orderservice.order.application.port.in.SubmitPaymentCommand;
import com.klmin.commerce.orderservice.order.application.port.in.SubmitPaymentUseCase;
import com.klmin.commerce.orderservice.order.domain.Money;
import com.klmin.commerce.orderservice.order.domain.Order;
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
import static org.awaitility.Awaitility.await;

/**
 * 쿠폰 사용 단계 (ADR 0028, 시나리오 24 의 order 쪽). 참여 서비스 역할은 테스트가 한다.
 * 할인 몫·쿠폰 사용 여부가 DB 에 저장되고 다시 읽히는 것, 커맨드에 실리는 값, 부분 취소 금액, 마지막 취소의 쿠폰 복원을 본다.
 */
@SpringBootTest
@Import({TestcontainersConfiguration.class, StubProductCatalogConfiguration.class})
@Testcontainers(disabledWithoutDocker = true)
class CouponOrderIntegrationTest {

    private static final UUID COUPON = UUID.fromString("01900000-0000-7000-8009-000000000001");

    @Autowired
    PlaceOrderUseCase placeOrderUseCase;

    @Autowired
    GetOrderUseCase getOrderUseCase;

    @Autowired
    GetOrderSagaUseCase getOrderSagaUseCase;

    @Autowired
    ListMyOrdersUseCase listMyOrdersUseCase;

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

    private Consumer<String, String> consumer;
    private final List<ConsumerRecord<String, String>> received = new ArrayList<>();

    @BeforeEach
    void subscribe() {
        consumer = consumerFactory.createConsumer("test-" + UUID.randomUUID(), "test");
        consumer.subscribe(List.of(Topics.INVENTORY_COMMAND, Topics.COUPON_COMMAND, Topics.POINT_COMMAND,
                Topics.PAYMENT_COMMAND, Topics.ORDER_EVENTS));
    }

    @AfterEach
    void close() {
        consumer.close();
    }

    @Test
    void couponOrder_completes_partialCancelKeepsCoupon_lastCancelRestoresIt() {
        // 합계 3,000 (2,000 + 1,000), 쿠폰 600 (몫 400 / 200), 포인트 500 → 결제 1,900
        UUID userId = uid(31);
        Order order = placeOrderUseCase.placeOrder(new PlaceOrderCommand(userId, List.of(
                new PlaceOrderCommand.Line(pid(10), 2, 1_000L),
                new PlaceOrderCommand.Line(pid(11), 1, 1_000L)), 500L, null, false, COUPON, 600L)).order();
        Order saved = getOrder(order);
        assertThat(saved.userCouponId()).isEqualTo(COUPON);
        assertThat(saved.couponDiscount()).isEqualTo(Money.of(600L));
        assertThat(saved.lines()).extracting(l -> l.discountShare().value()).containsExactly(400L, 200L);
        assertThat(saved.paidAmount()).isEqualTo(Money.of(1_900L));

        expect(order, Topics.INVENTORY_COMMAND, ReserveStock.TYPE, ReserveStock.class, null);
        reply(order, Topics.INVENTORY_REPLY, StockReserved.TYPE, new StockReserved(order.id()));
        UseCoupon use = expect(order, Topics.COUPON_COMMAND, UseCoupon.TYPE, UseCoupon.class, null);
        assertThat(use).isEqualTo(new UseCoupon(order.id(), userId, COUPON, 600L, 3_000L));
        reply(order, Topics.COUPON_REPLY, CouponUsed.TYPE, new CouponUsed(order.id()));
        assertThat(expect(order, Topics.POINT_COMMAND, UsePoint.TYPE, UsePoint.class, null).amount()).isEqualTo(500L);
        reply(order, Topics.POINT_REPLY, PointUsed.TYPE, new PointUsed(order.id()));
        // 결제 인증은 할인·포인트를 뺀 결제 금액으로 (ADR 0043)
        await().atMost(Duration.ofSeconds(30)).until(() -> saga(order) == SagaState.AWAITING_PAYMENT);
        submitPaymentUseCase.submitPayment(new SubmitPaymentCommand(order.id(), userId, "pk-" + order.id(), 1_900L));
        Pay pay = expect(order, Topics.PAYMENT_COMMAND, Pay.TYPE, Pay.class, null);
        assertThat(pay.amount()).isEqualTo(1_900L);
        assertThat(pay.paymentKey()).isEqualTo("pk-" + order.id());
        reply(order, Topics.PAYMENT_REPLY, PaymentApproved.TYPE, new PaymentApproved(order.id(), UUID.randomUUID()));
        OrderCompleted completed = expect(order, Topics.ORDER_EVENTS, OrderCompleted.TYPE, OrderCompleted.class, null);
        assertThat(completed.couponDiscount()).isEqualTo(600L);
        assertThat(completed.paidAmount()).isEqualTo(1_900L);
        await().atMost(Duration.ofSeconds(30)).untilAsserted(() ->
                assertThat(getOrder(order).status()).isEqualTo(OrderStatus.COMPLETED));
        // 목록도 할인을 뺀 결제 금액
        assertThat(listMyOrdersUseCase.listMyOrders(new ListMyOrdersQuery(userId, null, 10)))
                .singleElement().satisfies(s -> {
                    assertThat(s.couponDiscount()).isEqualTo(600L);
                    assertThat(s.paidAmount()).isEqualTo(1_900L);
                    assertThat(s.lines()).extracting(l -> l.discountShare()).containsExactly(400L, 200L);
                });

        // 1) 한 줄 취소: 1,000 - 200 = 800 을 현금으로. 쿠폰은 그대로
        UUID c1 = partialCancelUseCase.requestPartialCancel(
                new RequestPartialCancelCommand(order.id(), userId, List.of(pid(11)), null)).cancellationId();
        assertThat(expect(order, Topics.PAYMENT_COMMAND, RefundPaymentPartially.TYPE, RefundPaymentPartially.class, c1)
                .amount()).isEqualTo(800L);
        reply(order, Topics.PAYMENT_REPLY, PaymentPartiallyRefunded.TYPE, new PaymentPartiallyRefunded(order.id(), c1));
        expect(order, Topics.INVENTORY_COMMAND, ReturnStockLines.TYPE, ReturnStockLines.class, c1);
        reply(order, Topics.INVENTORY_REPLY, StockLinesReturned.TYPE, new StockLinesReturned(order.id(), c1));
        await().atMost(Duration.ofSeconds(30)).until(() -> saga(order) == SagaState.COMPLETED);
        assertThat(count(order, RestoreCoupon.TYPE)).isZero();

        // 2) 나머지 취소: 2,000 - 400 = 1,600 → 남은 현금 1,100 + 포인트 500, 그다음 쿠폰 복원
        cancelOrderUseCase.cancelOrder(new CancelOrderCommand(order.id(), userId));
        UUID c2 = getOrder(order).cancellationInProgress().orElseThrow().id();
        assertThat(expect(order, Topics.PAYMENT_COMMAND, RefundPaymentPartially.TYPE, RefundPaymentPartially.class, c2)
                .amount()).isEqualTo(1_100L);
        reply(order, Topics.PAYMENT_REPLY, PaymentPartiallyRefunded.TYPE, new PaymentPartiallyRefunded(order.id(), c2));
        assertThat(expect(order, Topics.POINT_COMMAND, RefundPointPartially.TYPE, RefundPointPartially.class, c2)
                .amount()).isEqualTo(500L);
        reply(order, Topics.POINT_REPLY, PointPartiallyRefunded.TYPE, new PointPartiallyRefunded(order.id(), c2));
        expect(order, Topics.COUPON_COMMAND, RestoreCoupon.TYPE, RestoreCoupon.class, null);
        await().atMost(Duration.ofSeconds(30)).until(() -> saga(order) == SagaState.PARTIAL_RESTORING_COUPON);
        reply(order, Topics.COUPON_REPLY, CouponRestored.TYPE, new CouponRestored(order.id()));
        expect(order, Topics.INVENTORY_COMMAND, ReturnStockLines.TYPE, ReturnStockLines.class, c2);
        reply(order, Topics.INVENTORY_REPLY, StockLinesReturned.TYPE, new StockLinesReturned(order.id(), c2));

        assertThat(expect(order, Topics.ORDER_EVENTS, OrderCancelled.TYPE, OrderCancelled.class, null)
                .afterCompletion()).isTrue();
        await().atMost(Duration.ofSeconds(30)).untilAsserted(() ->
                assertThat(getOrder(order).status()).isEqualTo(OrderStatus.CANCELLED));
    }

    @Test
    void couponUseFailed_releasesStock_withoutRestoring() {
        UUID userId = uid(32);
        Order order = placeOrderUseCase.placeOrder(new PlaceOrderCommand(userId, List.of(
                new PlaceOrderCommand.Line(pid(10), 1, 1_000L)), 0L, null, false, COUPON, 300L)).order();

        expect(order, Topics.INVENTORY_COMMAND, ReserveStock.TYPE, ReserveStock.class, null);
        reply(order, Topics.INVENTORY_REPLY, StockReserved.TYPE, new StockReserved(order.id()));
        expect(order, Topics.COUPON_COMMAND, UseCoupon.TYPE, UseCoupon.class, null);
        reply(order, Topics.COUPON_REPLY, CouponUseFailed.TYPE, new CouponUseFailed(order.id(), "DISCOUNT_MISMATCH"));
        expect(order, Topics.INVENTORY_COMMAND, ReleaseStock.TYPE, ReleaseStock.class, null);
        reply(order, Topics.INVENTORY_REPLY, StockReleased.TYPE, new StockReleased(order.id()));

        assertThat(expect(order, Topics.ORDER_EVENTS, OrderCancelled.TYPE, OrderCancelled.class, null).reason())
                .isEqualTo("DISCOUNT_MISMATCH");
        assertThat(count(order, RestoreCoupon.TYPE)).isZero();
        assertThat(count(order, UsePoint.TYPE) + count(order, Pay.TYPE)).isZero();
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
        poll();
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
