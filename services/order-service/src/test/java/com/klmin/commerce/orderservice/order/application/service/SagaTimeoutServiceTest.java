package com.klmin.commerce.orderservice.order.application.service;

import com.klmin.commerce.orderservice.order.application.port.in.StuckSagaResult;
import com.klmin.commerce.orderservice.order.application.port.in.PlaceOrderCommand;
import com.klmin.commerce.orderservice.order.application.port.in.SagaReplyCommand;
import com.klmin.commerce.orderservice.order.application.port.in.SubmitPaymentCommand;
import com.klmin.commerce.orderservice.order.application.service.OrderServiceTest.InMemoryOrders;
import com.klmin.commerce.orderservice.order.application.service.OrderServiceTest.InMemorySagas;
import com.klmin.commerce.orderservice.order.application.service.OrderServiceTest.Recording;
import com.klmin.commerce.orderservice.order.domain.Order;
import com.klmin.commerce.orderservice.order.domain.OrderSaga;
import com.klmin.commerce.orderservice.order.domain.OrderStatus;
import com.klmin.commerce.orderservice.order.domain.SagaEventType;
import com.klmin.commerce.orderservice.order.domain.SagaState;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

import static com.klmin.commerce.orderservice.TestProductIds.pid;
import static com.klmin.commerce.orderservice.TestUserIds.uid;
import static org.assertj.core.api.Assertions.assertThat;

class SagaTimeoutServiceTest {

    private static final Instant T0 = Instant.parse("2026-11-23T00:00:00Z");
    private static final Duration STEP = Duration.ofSeconds(30);
    private static final Duration AWAITING_PAYMENT = Duration.ofMinutes(10);

    private final MutableClock clock = new MutableClock(T0);
    private final InMemoryOrders orders = new InMemoryOrders();
    private final InMemorySagas sagas = new InMemorySagas();
    private final Recording sent = new Recording();
    private final InMemorySagaOutcomes outcomes = new InMemorySagaOutcomes();
    private final OrderService orderService =
            new OrderService(orders, orders, sagas, sent, sent, new InMemoryProcessedMessages(),
                    new InMemoryIdempotencyKeys(), new InMemoryCart(), outcomes, OrderServiceTest.CANCEL, OrderServiceTest.TIMEOUT, clock);
    private final SagaTimeoutService timeouts = new SagaTimeoutService(orders, orders, sagas, sent, sent, outcomes,
            new SagaTimeoutProperties(STEP, 1, 2, AWAITING_PAYMENT, 100), clock);

    private Order place(long pointAmount) {
        return orderService.placeOrder(new PlaceOrderCommand(uid(1), List.of(
                new PlaceOrderCommand.Line(pid(10), 2, 1_000L)), pointAmount)).order();
    }

    private void reply(Order order, SagaEventType type) {
        orderService.handle(UUID.randomUUID(), SagaReplyCommand.of(order.id(), type));
    }

    /** 결제 인증 대기에서 결제 인증을 보낸다 (ADR 0043) */
    private void submit(Order order) {
        orderService.submitPayment(new SubmitPaymentCommand(order.id(), uid(1), "pk-1", order.paidAmount().value()));
    }

    /** 스케줄러 한 번 분량 */
    private void scan() {
        timeouts.findStuckSagas().forEach(s -> timeouts.handleTimeout(s.orderId()));
    }

    @Test
    void stuckSagaIsFound_onlyAfterStepTimeout() {
        Order order = place(0L);

        clock.advance(STEP.minusSeconds(1));
        assertThat(timeouts.findStuckSagas()).isEmpty();

        clock.advance(Duration.ofSeconds(2));
        assertThat(timeouts.findStuckSagas()).extracting(StuckSagaResult::orderId).containsExactly(order.id());
    }

    @Test
    void resendsCommand_thenCompensates_andCancelsOrder() {
        Order order = place(0L);

        clock.advance(STEP);
        scan();
        assertThat(sent.log).containsExactly("reserveStock:" + order.id(), "reserveStock:" + order.id());

        clock.advance(STEP);
        scan();
        assertThat(sent.log).last().isEqualTo("releaseStock:" + order.id());
        assertThat(sagas.store.get(order.id()).state()).isEqualTo(SagaState.RELEASING_STOCK);
        assertThat(orders.store.get(order.id()).status()).isEqualTo(OrderStatus.PENDING);

        reply(order, SagaEventType.STOCK_RELEASED);
        assertThat(orders.store.get(order.id()).status()).isEqualTo(OrderStatus.CANCELLED);
        assertThat(orders.store.get(order.id()).cancelReason())
                .isEqualTo("timeout: no reply in RESERVING_STOCK after 1 resends");
        assertThat(sent.log).last().isEqualTo("cancelled:" + order.id());
        // 시작부터 보상이 끝날 때까지: 재전송 대기 + 포기 대기
        assertThat(outcomes.recorded).containsExactly(
                new InMemorySagaOutcomes.Outcome(SagaState.CANCELLED, STEP.multipliedBy(2)));
    }

    @Test
    void replyBetweenScanAndLock_winsOverTimeout() {
        Order order = place(0L);
        clock.advance(STEP);
        List<StuckSagaResult> stuck = timeouts.findStuckSagas();

        // 스캔과 잠금 사이에 응답이 와서 다음 단계로 갔다
        reply(order, SagaEventType.STOCK_RESERVED);
        int before = sent.log.size();

        assertThat(timeouts.handleTimeout(stuck.getFirst().orderId())).isFalse();
        assertThat(sent.log).hasSize(before);
        assertThat(sagas.store.get(order.id()).state()).isEqualTo(SagaState.AWAITING_PAYMENT);
    }

    @Test
    void secondHandlerForSameSaga_doesNothing() {
        Order order = place(0L);
        clock.advance(STEP);

        assertThat(timeouts.handleTimeout(order.id())).isTrue();
        // 다른 인스턴스가 같은 스캔 결과로 다시 처리하려 해도, 방금 재전송해 updatedAt 이 바뀌었으므로 건너뛴다
        assertThat(timeouts.handleTimeout(order.id())).isFalse();
        assertThat(sent.log).containsExactly("reserveStock:" + order.id(), "reserveStock:" + order.id());
    }

    @Test
    void paying_asksAgain_thenCancelsPayment() {
        Order order = place(0L);
        reply(order, SagaEventType.STOCK_RESERVED);
        submit(order);

        for (int i = 0; i < 3; i++) {
            clock.advance(STEP);
            scan();
        }

        assertThat(sent.log).endsWith("pay:" + order.id() + ":" + uid(1) + ":2000:pk-1",
                "pay:" + order.id() + ":" + uid(1) + ":2000:pk-1", "pay:" + order.id() + ":" + uid(1) + ":2000:pk-1",
                "cancelPayment:" + order.id() + ":" + uid(1) + ":2000");
        assertThat(sagas.store.get(order.id()).state()).isEqualTo(SagaState.CANCELLING_PAYMENT);

        reply(order, SagaEventType.PAYMENT_CANCELLED);
        reply(order, SagaEventType.STOCK_RELEASED);
        assertThat(orders.store.get(order.id()).status()).isEqualTo(OrderStatus.CANCELLED);
        assertThat(orders.store.get(order.id()).cancelReason()).isEqualTo("timeout: no reply in PAYING after 2 resends");
    }

    // ADR 0043: 사용자를 기다리는 단계는 stepTimeout 이 아니라 awaitingPayment 가 지나야 스캔에 걸린다
    @Test
    void awaitingPayment_isFound_onlyAfterAwaitingPaymentTimeout_notStepTimeout() {
        Order order = place(0L);
        reply(order, SagaEventType.STOCK_RESERVED);
        assertThat(sagas.store.get(order.id()).state()).isEqualTo(SagaState.AWAITING_PAYMENT);
        int before = sent.log.size();

        clock.advance(STEP.multipliedBy(3));
        assertThat(timeouts.findStuckSagas()).isEmpty();
        // 스캔과 상관없이 불려도 아직이면 아무것도 하지 않는다
        assertThat(timeouts.handleTimeout(order.id())).isFalse();

        clock.advance(AWAITING_PAYMENT.minus(STEP.multipliedBy(3)).minusSeconds(1));
        assertThat(timeouts.findStuckSagas()).isEmpty();

        clock.advance(Duration.ofSeconds(1));
        assertThat(timeouts.findStuckSagas()).extracting(StuckSagaResult::orderId).containsExactly(order.id());
        assertThat(sent.log).hasSize(before);
    }

    @Test
    void awaitingPaymentExpired_compensatesWithoutPaymentCancel_andCancelsOrder() {
        Order order = place(500L);
        reply(order, SagaEventType.STOCK_RESERVED);
        reply(order, SagaEventType.POINT_USED);
        sent.log.clear();

        clock.advance(AWAITING_PAYMENT);
        scan();

        // 결제를 승인하지 않았으니 결제 취소 없이 포인트 환불부터
        assertThat(sent.log).containsExactly("refundPoint:" + order.id());
        OrderSaga saga = sagas.store.get(order.id());
        assertThat(saga.state()).isEqualTo(SagaState.REFUNDING_POINT);
        assertThat(saga.history().getLast().event()).isEqualTo(OrderSaga.PAYMENT_WAIT_EXPIRED);

        reply(order, SagaEventType.POINT_REFUNDED);
        reply(order, SagaEventType.STOCK_RELEASED);
        assertThat(orders.store.get(order.id()).status()).isEqualTo(OrderStatus.CANCELLED);
        assertThat(orders.store.get(order.id()).cancelReason())
                .isEqualTo("timeout: no payment in AWAITING_PAYMENT for 600s");
        assertThat(sent.log).noneMatch(l -> l.startsWith("pay:") || l.startsWith("cancelPayment:"));
    }

    @Test
    void payingAfterSubmit_usesStepTimeoutAgain() {
        Order order = place(0L);
        reply(order, SagaEventType.STOCK_RESERVED);
        clock.advance(Duration.ofMinutes(5));
        submit(order);

        clock.advance(STEP);
        assertThat(timeouts.findStuckSagas()).extracting(StuckSagaResult::orderId).containsExactly(order.id());
        scan();
        assertThat(sent.log).last().isEqualTo("pay:" + order.id() + ":" + uid(1) + ":2000:pk-1");
    }

    @Test
    void finishedSagas_areNotScanned() {
        Order order = place(0L);
        reply(order, SagaEventType.STOCK_RESERVATION_FAILED);

        clock.advance(Duration.ofDays(1));

        assertThat(timeouts.findStuckSagas()).isEmpty();
    }

    static final class MutableClock extends Clock {

        private Instant now;

        MutableClock(Instant now) {
            this.now = now;
        }

        void advance(Duration duration) {
            now = now.plus(duration);
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now;
        }
    }
}
