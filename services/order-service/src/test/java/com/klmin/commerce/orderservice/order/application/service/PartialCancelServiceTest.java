package com.klmin.commerce.orderservice.order.application.service;

import com.klmin.commerce.orderservice.common.error.DomainValidationException;
import com.klmin.commerce.orderservice.order.application.OrderNotFoundException;
import com.klmin.commerce.orderservice.order.application.port.in.CancelOrderCommand;
import com.klmin.commerce.orderservice.order.application.port.in.PlaceOrderCommand;
import com.klmin.commerce.orderservice.order.application.port.in.RequestPartialCancelCommand;
import com.klmin.commerce.orderservice.order.application.port.in.RequestPartialCancelResult;
import com.klmin.commerce.orderservice.order.application.port.in.SagaReplyCommand;
import com.klmin.commerce.orderservice.order.application.port.in.SubmitPaymentCommand;
import com.klmin.commerce.orderservice.order.application.service.OrderServiceTest.InMemoryOrders;
import com.klmin.commerce.orderservice.order.application.service.OrderServiceTest.InMemorySagas;
import com.klmin.commerce.orderservice.order.application.service.OrderServiceTest.Recording;
import com.klmin.commerce.orderservice.order.application.service.SagaTimeoutServiceTest.MutableClock;
import com.klmin.commerce.orderservice.order.domain.CancellationConflictException;
import com.klmin.commerce.orderservice.order.domain.Order;
import com.klmin.commerce.orderservice.order.domain.OrderCancellation;
import com.klmin.commerce.orderservice.order.domain.OrderSaga;
import com.klmin.commerce.orderservice.order.domain.OrderStatus;
import com.klmin.commerce.orderservice.order.domain.SagaEventType;
import com.klmin.commerce.orderservice.order.domain.SagaState;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static com.klmin.commerce.orderservice.TestProductIds.pid;
import static com.klmin.commerce.orderservice.TestUserIds.uid;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 부분 취소·반품 유스케이스 (ADR 0024): 현금 먼저 배분, 부분 → 나머지 전체, 늦은 응답, 같은 요청, 기한, 소유권, 타임아웃 재전송
 */
class PartialCancelServiceTest {

    private static final Instant T0 = Instant.parse("2026-12-01T00:00:00Z");
    private static final Duration STEP = Duration.ofSeconds(30);

    private final MutableClock clock = new MutableClock(T0);
    private final InMemoryOrders orders = new InMemoryOrders();
    private final InMemorySagas sagas = new InMemorySagas();
    private final Recording sent = new Recording();
    private final InMemorySagaOutcomes outcomes = new InMemorySagaOutcomes();
    private final OrderService service = new OrderService(orders, orders, sagas, sent, sent,
            new InMemoryProcessedMessages(), new InMemoryIdempotencyKeys(), new InMemoryCart(), outcomes,
            OrderServiceTest.CANCEL, OrderServiceTest.TIMEOUT, clock);
    private final SagaTimeoutService timeouts = new SagaTimeoutService(orders, orders, sagas, sent, sent, outcomes,
            new SagaTimeoutProperties(STEP, 1, 2, Duration.ofMinutes(10), 100), clock);

    /** 합계 2,800 (2,000 + 500 + 300), 포인트 1,000, 결제 1,800. 완료까지 진행 */
    private Order completedOrder() {
        Order order = service.placeOrder(new PlaceOrderCommand(uid(1), List.of(
                new PlaceOrderCommand.Line(pid(10), 2, 1_000L),
                new PlaceOrderCommand.Line(pid(11), 1, 500L),
                new PlaceOrderCommand.Line(pid(12), 1, 300L)), 1_000L)).order();
        reply(order, SagaEventType.STOCK_RESERVED, null);
        reply(order, SagaEventType.POINT_USED, null);
        service.submitPayment(new SubmitPaymentCommand(order.id(), uid(1), "pk-1", order.paidAmount().value()));
        reply(order, SagaEventType.PAYMENT_APPROVED, null);
        assertThat(orders.store.get(order.id()).status()).isEqualTo(OrderStatus.COMPLETED);
        sent.log.clear();
        return order;
    }

    private void reply(Order order, SagaEventType type, UUID cancellationId) {
        service.handle(UUID.randomUUID(), new SagaReplyCommand(order.id(), type, null, cancellationId));
    }

    private RequestPartialCancelResult partialCancel(Order order, String reason, UUID... productIds) {
        return service.requestPartialCancel(
                new RequestPartialCancelCommand(order.id(), uid(1), List.of(productIds), reason));
    }

    private Order stored(Order order) {
        return orders.store.get(order.id());
    }

    @Test
    void partialThenRest_refundsCashFirst_andLastCancellationPublishesOrderCancelledOnly() {
        Order order = completedOrder();

        // 첫 취소 2,000: 현금 1,800(결제 전부) + 포인트 200
        UUID c1 = partialCancel(order, "사이즈", pid(10)).cancellationId();
        assertThat(sent.log).containsExactly("refundPaymentPartially:" + c1 + ":1800");
        assertThat(sagas.store.get(order.id()).state()).isEqualTo(SagaState.PARTIAL_REFUNDING_PAYMENT);
        reply(order, SagaEventType.PAYMENT_PARTIALLY_REFUNDED, c1);
        reply(order, SagaEventType.POINT_PARTIALLY_REFUNDED, c1);
        reply(order, SagaEventType.STOCK_LINES_RETURNED, c1);

        assertThat(sent.log).containsExactly(
                "refundPaymentPartially:" + c1 + ":1800",
                "refundPointPartially:" + c1 + ":200",
                "returnStockLines:" + c1 + ":[" + pid(10) + "]",
                "partiallyCancelled:" + c1 + ":1800:200");
        assertThat(stored(order).status()).isEqualTo(OrderStatus.COMPLETED);
        assertThat(stored(order).cancellation(c1).orElseThrow().status()).isEqualTo(OrderCancellation.Status.COMPLETED);
        assertThat(sagas.store.get(order.id()).state()).isEqualTo(SagaState.COMPLETED);
        assertThat(sagas.store.get(order.id()).currentCancel()).isNull();
        sent.log.clear();

        // 나머지 800: 남은 현금이 없어 포인트로만. 결제 단계를 건너뛴다
        UUID c2 = partialCancel(order, "반품", pid(11), pid(12)).cancellationId();
        assertThat(sent.log).containsExactly("refundPointPartially:" + c2 + ":800");
        reply(order, SagaEventType.POINT_PARTIALLY_REFUNDED, c2);
        reply(order, SagaEventType.STOCK_LINES_RETURNED, c2);

        assertThat(sent.log).containsExactly(
                "refundPointPartially:" + c2 + ":800",
                "returnStockLines:" + c2 + ":[" + pid(11) + ", " + pid(12) + "]",
                "cancelled:" + order.id() + ":afterCompletion");
        Order cancelled = stored(order);
        assertThat(cancelled.status()).isEqualTo(OrderStatus.CANCELLED);
        assertThat(cancelled.cancelReason()).isEqualTo("반품");
        // 모든 줄을 취소하면 현금·포인트 환불 합이 결제 금액·사용 포인트와 같다
        assertThat(cancelled.cancellations()).extracting(c -> c.refundAmount().value()).containsExactly(1_800L, 0L);
        assertThat(cancelled.cancellations()).extracting(c -> c.refundPoint().value()).containsExactly(200L, 800L);
        OrderSaga saga = sagas.store.get(order.id());
        assertThat(saga.state()).isEqualTo(SagaState.CANCELLED);
        assertThat(saga.afterCompletion()).isTrue();
        // 부분 취소는 Saga 처리 시간 지표에 다시 넣지 않는다
        assertThat(outcomes.recorded).extracting(InMemorySagaOutcomes.Outcome::result)
                .containsExactly(SagaState.COMPLETED);
    }

    // 늦게 온 앞 취소의 응답, 취소 건 id 가 없는 응답은 지금 취소 건을 진행시키지 않는다
    @Test
    void lateReplyOfPreviousCancellation_isIgnored() {
        Order order = completedOrder();
        UUID c1 = partialCancel(order, null, pid(10)).cancellationId();
        reply(order, SagaEventType.PAYMENT_PARTIALLY_REFUNDED, c1);
        reply(order, SagaEventType.POINT_PARTIALLY_REFUNDED, c1);
        reply(order, SagaEventType.STOCK_LINES_RETURNED, c1);
        UUID c2 = partialCancel(order, null, pid(11)).cancellationId();
        sent.log.clear();

        reply(order, SagaEventType.POINT_PARTIALLY_REFUNDED, c1);
        reply(order, SagaEventType.POINT_PARTIALLY_REFUNDED, null);
        reply(order, SagaEventType.STOCK_LINES_RETURNED, c2);

        assertThat(sent.log).isEmpty();
        assertThat(sagas.store.get(order.id()).state()).isEqualTo(SagaState.PARTIAL_REFUNDING_POINT);
        assertThat(sagas.store.get(order.id()).currentCancel().cancellationId()).isEqualTo(c2);
    }

    @Test
    void sameRequestAgain_returnsSameCancellation_otherRequestsWhileInProgressAre409() {
        Order order = completedOrder();
        UUID c1 = partialCancel(order, null, pid(10), pid(11)).cancellationId();

        assertThat(partialCancel(order, null, pid(11), pid(10)).cancellationId()).isEqualTo(c1);
        assertThat(sent.log).hasSize(1);
        assertThatThrownBy(() -> partialCancel(order, null, pid(12)))
                .isInstanceOfSatisfying(CancellationConflictException.class, e -> assertThat(e.code())
                        .isEqualTo(CancellationConflictException.Code.CANCELLATION_IN_PROGRESS));
        // 전체 취소도 진행 중인 부분 취소가 끝난 뒤에
        assertThatThrownBy(() -> service.cancelOrder(new CancelOrderCommand(order.id(), uid(1))))
                .isInstanceOf(CancellationConflictException.class);
        assertThat(stored(order).cancellations()).hasSize(1);
        assertThat(sent.log).hasSize(1);
    }

    @Test
    void returnWindow_isSevenDaysFromCompletion_forPartialAndFullCancel() {
        Order order = completedOrder();

        clock.advance(Duration.ofDays(7).plusSeconds(1));

        assertThatThrownBy(() -> partialCancel(order, null, pid(10)))
                .isInstanceOfSatisfying(CancellationConflictException.class, e -> assertThat(e.code())
                        .isEqualTo(CancellationConflictException.Code.RETURN_WINDOW_EXPIRED));
        assertThatThrownBy(() -> service.cancelOrder(new CancelOrderCommand(order.id(), uid(1))))
                .isInstanceOfSatisfying(CancellationConflictException.class, e -> assertThat(e.code())
                        .isEqualTo(CancellationConflictException.Code.RETURN_WINDOW_EXPIRED));
        assertThat(stored(order).cancellations()).isEmpty();
        assertThat(sagas.store.get(order.id()).state()).isEqualTo(SagaState.COMPLETED);
        assertThat(sent.log).isEmpty();
    }

    @Test
    void returnWindow_lastMomentIsAccepted() {
        Order order = completedOrder();
        clock.advance(Duration.ofDays(7));

        assertThat(partialCancel(order, null, pid(10)).cancellationId()).isNotNull();
    }

    @Test
    void othersOrder_404_pendingOrder_409_invalidProducts_400_alreadyCancelled_409() {
        Order order = completedOrder();
        assertThatThrownBy(() -> service.requestPartialCancel(
                new RequestPartialCancelCommand(order.id(), uid(2), List.of(pid(10)), null)))
                .isInstanceOf(OrderNotFoundException.class);
        assertThatThrownBy(() -> partialCancel(order, null, pid(99))).isInstanceOf(DomainValidationException.class);
        assertThatThrownBy(() -> partialCancel(order, null)).isInstanceOf(DomainValidationException.class);
        assertThatThrownBy(() -> partialCancel(order, null, pid(10), pid(10)))
                .isInstanceOf(DomainValidationException.class);
        assertThat(sent.log).isEmpty();

        UUID c1 = partialCancel(order, null, pid(10)).cancellationId();
        reply(order, SagaEventType.PAYMENT_PARTIALLY_REFUNDED, c1);
        reply(order, SagaEventType.POINT_PARTIALLY_REFUNDED, c1);
        reply(order, SagaEventType.STOCK_LINES_RETURNED, c1);
        assertThatThrownBy(() -> partialCancel(order, null, pid(10), pid(11)))
                .isInstanceOfSatisfying(CancellationConflictException.class, e -> assertThat(e.code())
                        .isEqualTo(CancellationConflictException.Code.ALREADY_CANCELLED));

        Order pending = service.placeOrder(new PlaceOrderCommand(uid(1), List.of(
                new PlaceOrderCommand.Line(pid(10), 1, 1_000L)), 0L)).order();
        assertThatThrownBy(() -> partialCancel(pending, null, pid(10)))
                .isInstanceOfSatisfying(CancellationConflictException.class, e -> assertThat(e.code())
                        .isEqualTo(CancellationConflictException.Code.NOT_COMPLETED));
    }

    // 부분 취소 단계도 보상 단계라 응답이 없으면 같은 커맨드(같은 취소 건·금액)를 포기하지 않고 다시 보낸다
    @Test
    void timeoutInPartialStep_resendsSameCommand() {
        Order order = completedOrder();
        UUID c1 = partialCancel(order, null, pid(11)).cancellationId();

        for (int i = 0; i < 3; i++) {
            clock.advance(STEP);
            timeouts.findStuckSagas().forEach(s -> timeouts.handleTimeout(s.orderId()));
        }

        assertThat(sent.log).containsOnly("refundPaymentPartially:" + c1 + ":500").hasSize(4);
        assertThat(sagas.store.get(order.id()).state()).isEqualTo(SagaState.PARTIAL_REFUNDING_PAYMENT);
    }

    // ADR 0020 의 완료 후 취소(배포 전 요청)가 진행 중인 주문: 전체 취소는 멱등, 부분 취소는 409
    @Test
    void legacyCancelInProgress_fullCancelIsIdempotent_partialCancelIs409() {
        Order order = completedOrder();
        OrderSaga saga = sagas.store.get(order.id());
        saga.requestCancel(T0);
        sagas.update(saga);
        Order stored = stored(order);
        stored.requestCancel(T0);
        orders.update(stored);

        assertThat(service.cancelOrder(new CancelOrderCommand(order.id(), uid(1))).inProgress()).isTrue();
        assertThatThrownBy(() -> partialCancel(order, null, pid(10)))
                .isInstanceOf(CancellationConflictException.class);
        assertThat(sent.log).isEmpty();
        assertThat(stored(order).cancellations()).isEmpty();
    }
}
