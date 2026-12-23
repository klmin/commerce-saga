package com.klmin.commerce.orderservice.order.application.service;

import com.klmin.commerce.orderservice.common.error.DomainValidationException;
import com.klmin.commerce.orderservice.order.application.IdempotencyKeyReusedException;
import com.klmin.commerce.orderservice.order.application.OrderNotFoundException;
import com.klmin.commerce.orderservice.order.application.SagaNotFoundException;
import com.klmin.commerce.orderservice.order.application.port.in.GetOrderQuery;
import com.klmin.commerce.orderservice.order.application.port.in.PlaceOrderCommand;
import com.klmin.commerce.orderservice.order.application.port.in.PlaceOrderResult;
import com.klmin.commerce.orderservice.order.application.port.in.SagaReplyCommand;
import com.klmin.commerce.orderservice.order.application.port.in.SubmitPaymentCommand;
import com.klmin.commerce.orderservice.order.application.port.out.LoadOrderPort;
import com.klmin.commerce.orderservice.order.application.port.out.OrderEventPort;
import com.klmin.commerce.orderservice.order.application.port.out.OrderSagaPort;
import com.klmin.commerce.orderservice.order.application.port.out.SagaCommandPort;
import com.klmin.commerce.orderservice.order.application.port.out.SaveOrderPort;
import com.klmin.commerce.orderservice.order.domain.Money;
import com.klmin.commerce.orderservice.order.domain.Order;
import com.klmin.commerce.orderservice.order.domain.OrderSaga;
import com.klmin.commerce.orderservice.order.domain.OrderStatus;
import com.klmin.commerce.orderservice.order.domain.PaymentConflictException;
import com.klmin.commerce.orderservice.order.domain.Points;
import com.klmin.commerce.orderservice.order.domain.SagaEventType;
import com.klmin.commerce.orderservice.order.domain.SagaState;
import com.klmin.commerce.orderservice.order.domain.UserId;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static com.klmin.commerce.orderservice.TestProductIds.pid;
import static com.klmin.commerce.orderservice.TestUserIds.uid;
import static com.klmin.commerce.orderservice.order.domain.SagaEventType.PAYMENT_APPROVED;
import static com.klmin.commerce.orderservice.order.domain.SagaEventType.PAYMENT_FAILED;
import static com.klmin.commerce.orderservice.order.domain.SagaEventType.POINT_REFUNDED;
import static com.klmin.commerce.orderservice.order.domain.SagaEventType.POINT_USED;
import static com.klmin.commerce.orderservice.order.domain.SagaEventType.STOCK_RELEASED;
import static com.klmin.commerce.orderservice.order.domain.SagaEventType.STOCK_RESERVATION_FAILED;
import static com.klmin.commerce.orderservice.order.domain.SagaEventType.STOCK_RESERVED;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class OrderServiceTest {

    private static final Instant NOW = Instant.parse("2026-11-22T00:00:00Z");
    /** 완료 후 취소·반품 기간 7일 (ADR 0024) */
    static final OrderCancelProperties CANCEL = new OrderCancelProperties(java.time.Duration.ofDays(7));
    /** 결제 대기 10분 (ADR 0043) */
    static final SagaTimeoutProperties TIMEOUT =
            new SagaTimeoutProperties(java.time.Duration.ofSeconds(30), 3, 10, java.time.Duration.ofMinutes(10), 100);

    private final InMemoryOrders orders = new InMemoryOrders();
    private final InMemorySagas sagas = new InMemorySagas();
    private final Recording sent = new Recording();
    private final InMemoryProcessedMessages processed = new InMemoryProcessedMessages();
    private final InMemoryIdempotencyKeys keys = new InMemoryIdempotencyKeys();
    private final InMemorySagaOutcomes outcomes = new InMemorySagaOutcomes();
    private final OrderService service =
            new OrderService(orders, orders, sagas, sent, sent, processed, keys, new InMemoryCart(), outcomes,
                    CANCEL, TIMEOUT, Clock.fixed(NOW, ZoneOffset.UTC));

    /** 합계 2,500 */
    private Order place(UUID userId, long pointAmount) {
        return service.placeOrder(new PlaceOrderCommand(userId, List.of(
                new PlaceOrderCommand.Line(pid(10), 2, 1_000L),
                new PlaceOrderCommand.Line(pid(11), 1, 500L)), pointAmount)).order();
    }

    private void reply(Order order, SagaEventType type) {
        service.handle(UUID.randomUUID(), new SagaReplyCommand(order.id(), type, type.name().endsWith("FAILED") ? "why" : null));
    }

    /** 결제 인증 대기에서 주문한 사용자가 결제 인증을 보낸다 (ADR 0043) */
    private boolean submit(Order order) {
        return submit(order, uid(1), "pk-1");
    }

    private boolean submit(Order order, UUID userId, String paymentKey) {
        return service.submitPayment(new SubmitPaymentCommand(order.id(), userId, paymentKey,
                order.paidAmount().value()));
    }

    @Test
    void placeOrder_savesOrderAndSaga_andRequestsStockReservation() {
        Order order = place(uid(1), 1_000L);

        assertThat(orders.store.get(order.id()).status()).isEqualTo(OrderStatus.PENDING);
        assertThat(sagas.store.get(order.id()).state()).isEqualTo(SagaState.RESERVING_STOCK);
        assertThat(sent.log).containsExactly("reserveStock:" + order.id());
    }

    @Test
    void placeOrder_assignsTimeOrderedUuidV7() {
        Order order = place(uid(1), 0L);

        assertThat(order.id().version()).isEqualTo(7);
    }

    private PlaceOrderResult placeWithKey(UUID userId, String key, long pointAmount, PlaceOrderCommand.Line... lines) {
        return service.placeOrder(new PlaceOrderCommand(userId, List.of(lines), pointAmount, key));
    }

    @Test
    void sameIdempotencyKey_sameBody_returnsFirstOrder_withoutSecondSaga() {
        PlaceOrderResult first = placeWithKey(uid(1), "k-1", 0L, new PlaceOrderCommand.Line(pid(10), 2, 1_000L));
        PlaceOrderResult again = placeWithKey(uid(1), "k-1", 0L, new PlaceOrderCommand.Line(pid(10), 2, 1_000L));

        assertThat(first.created()).isTrue();
        assertThat(again.created()).isFalse();
        assertThat(again.order().id()).isEqualTo(first.order().id());
        assertThat(orders.store).hasSize(1);
        assertThat(sagas.store).hasSize(1);
        assertThat(sent.log).containsExactly("reserveStock:" + first.order().id());
    }

    @Test
    void sameIdempotencyKey_lineOrderDiffers_isSameRequest() {
        PlaceOrderResult first = placeWithKey(uid(1), "k-1", 0L,
                new PlaceOrderCommand.Line(pid(10), 2, 1_000L), new PlaceOrderCommand.Line(pid(11), 1, 500L));
        PlaceOrderResult again = placeWithKey(uid(1), "k-1", 0L,
                new PlaceOrderCommand.Line(pid(11), 1, 500L), new PlaceOrderCommand.Line(pid(10), 2, 1_000L));

        assertThat(again.created()).isFalse();
        assertThat(again.order().id()).isEqualTo(first.order().id());
    }

    @Test
    void sameIdempotencyKey_differentBody_isRejected_andCreatesNothing() {
        placeWithKey(uid(1), "k-1", 0L, new PlaceOrderCommand.Line(pid(10), 2, 1_000L));

        assertThatThrownBy(() -> placeWithKey(uid(1), "k-1", 0L, new PlaceOrderCommand.Line(pid(10), 3, 1_000L)))
                .isInstanceOf(IdempotencyKeyReusedException.class);
        assertThatThrownBy(() -> placeWithKey(uid(1), "k-1", 500L, new PlaceOrderCommand.Line(pid(10), 2, 1_000L)))
                .isInstanceOf(IdempotencyKeyReusedException.class);
        assertThat(orders.store).hasSize(1);
        assertThat(sent.log).hasSize(1);
    }

    @Test
    void idempotencyKey_isScopedPerUser() {
        PlaceOrderResult mine = placeWithKey(uid(1), "k-1", 0L, new PlaceOrderCommand.Line(pid(10), 2, 1_000L));
        PlaceOrderResult theirs = placeWithKey(uid(2), "k-1", 0L, new PlaceOrderCommand.Line(pid(10), 2, 1_000L));

        assertThat(theirs.created()).isTrue();
        assertThat(theirs.order().id()).isNotEqualTo(mine.order().id());
        assertThat(theirs.order().userId()).isEqualTo(UserId.of(uid(2)));
    }

    @Test
    void withoutIdempotencyKey_everyRequestCreatesOrder() {
        Order a = place(uid(1), 0L);
        Order b = place(uid(1), 0L);

        assertThat(a.id()).isNotEqualTo(b.id());
        assertThat(keys.store).isEmpty();
    }

    @Test
    void invalidIdempotencyKey_isDomainValidationError() {
        List<PlaceOrderCommand.Line> lines = List.of(new PlaceOrderCommand.Line(pid(10), 1, 1_000L));

        assertThatThrownBy(() -> new PlaceOrderCommand(uid(1), lines, 0L, ""))
                .isInstanceOf(DomainValidationException.class);
        assertThatThrownBy(() -> new PlaceOrderCommand(uid(1), lines, 0L, "has space"))
                .isInstanceOf(DomainValidationException.class);
        assertThatThrownBy(() -> new PlaceOrderCommand(uid(1), lines, 0L, "가나다"))
                .isInstanceOf(DomainValidationException.class);
        assertThatThrownBy(() -> new PlaceOrderCommand(uid(1), lines, 0L, "x".repeat(101)))
                .isInstanceOf(DomainValidationException.class);
        assertThat(new PlaceOrderCommand(uid(1), lines, 0L, "x".repeat(100)).idempotencyKey()).hasSize(100);
    }

    @Test
    void happyPath_sendsEachCommandOnce_andPublishesOrderCompleted() {
        Order order = place(uid(1), 1_000L);

        reply(order, STOCK_RESERVED);
        reply(order, POINT_USED);
        // 결제 인증을 기다린다: 보낼 커맨드가 없다 (ADR 0043)
        assertThat(sagas.store.get(order.id()).state()).isEqualTo(SagaState.AWAITING_PAYMENT);
        assertThat(sent.log).last().isEqualTo("usePoint:" + order.id() + ":" + uid(1) + ":1000");
        assertThat(submit(order)).isTrue();
        reply(order, PAYMENT_APPROVED);

        assertThat(sent.log).containsExactly(
                "reserveStock:" + order.id(),
                "usePoint:" + order.id() + ":" + uid(1) + ":1000",
                "pay:" + order.id() + ":" + uid(1) + ":1500:pk-1",
                "completed:" + order.id());
        assertThat(orders.store.get(order.id()).status()).isEqualTo(OrderStatus.COMPLETED);
        assertThat(sagas.store.get(order.id()).state()).isEqualTo(SagaState.COMPLETED);
        assertThat(outcomes.recorded).extracting(InMemorySagaOutcomes.Outcome::result)
                .containsExactly(SagaState.COMPLETED);
    }

    @Test
    void lateReplyAfterFinish_doesNotRecordOutcomeAgain() {
        Order order = place(uid(1), 0L);
        reply(order, STOCK_RESERVED);
        submit(order);
        reply(order, PAYMENT_APPROVED);

        // 다른 messageId 로 늦게 온 같은 응답: Saga 는 이미 끝나 Ignore
        reply(order, PAYMENT_APPROVED);

        assertThat(outcomes.recorded).extracting(InMemorySagaOutcomes.Outcome::result)
                .containsExactly(SagaState.COMPLETED);
    }

    @Test
    void paymentFailed_compensatesInReverseOrder_andPublishesOrderCancelled() {
        Order order = place(uid(1), 1_000L);
        reply(order, STOCK_RESERVED);
        reply(order, POINT_USED);
        submit(order);

        reply(order, PAYMENT_FAILED);
        reply(order, POINT_REFUNDED);
        reply(order, STOCK_RELEASED);

        assertThat(sent.log).endsWith(
                "refundPoint:" + order.id(),
                "releaseStock:" + order.id(),
                "cancelled:" + order.id());
        Order saved = orders.store.get(order.id());
        assertThat(saved.status()).isEqualTo(OrderStatus.CANCELLED);
        assertThat(saved.cancelReason()).isEqualTo("why");
        assertThat(outcomes.recorded).extracting(InMemorySagaOutcomes.Outcome::result)
                .containsExactly(SagaState.CANCELLED);
    }

    private static final UUID COUPON = UUID.fromString("01900000-0000-7000-8009-000000000001");

    /** 합계 2,500, 쿠폰 할인 1,000 (몫 800 / 200), 포인트 500 → 결제 1,000 */
    private Order placeWithCoupon() {
        return service.placeOrder(new PlaceOrderCommand(uid(1), List.of(
                new PlaceOrderCommand.Line(pid(10), 2, 1_000L),
                new PlaceOrderCommand.Line(pid(11), 1, 500L)), 500L, null, false, COUPON, 1_000L)).order();
    }

    // ADR 0028: 재고 다음 쿠폰, 그다음 포인트·결제. 완료 이벤트에 할인액
    @Test
    void coupon_isUsedAfterStock_beforePoint() {
        Order order = placeWithCoupon();
        assertThat(orders.store.get(order.id()).lines()).extracting(l -> l.discountShare().value())
                .containsExactly(800L, 200L);

        reply(order, STOCK_RESERVED);
        reply(order, SagaEventType.COUPON_USED);
        reply(order, POINT_USED);
        submit(order);
        reply(order, PAYMENT_APPROVED);

        assertThat(sent.log).containsExactly(
                "reserveStock:" + order.id(),
                "useCoupon:" + order.id() + ":" + COUPON + ":1000:2500",
                "usePoint:" + order.id() + ":" + uid(1) + ":500",
                "pay:" + order.id() + ":" + uid(1) + ":1000:pk-1",
                "completed:" + order.id());
        assertThat(sagas.store.get(order.id()).couponUsed()).isTrue();
    }

    @Test
    void couponUseFailed_releasesStock_andCancelsWithReason() {
        Order order = placeWithCoupon();
        reply(order, STOCK_RESERVED);

        service.handle(UUID.randomUUID(), new SagaReplyCommand(order.id(), SagaEventType.COUPON_USE_FAILED,
                "DISCOUNT_MISMATCH"));
        reply(order, STOCK_RELEASED);

        assertThat(sent.log).endsWith("releaseStock:" + order.id(), "cancelled:" + order.id());
        assertThat(sent.log).noneMatch(l -> l.startsWith("restoreCoupon"));
        assertThat(orders.store.get(order.id()).cancelReason()).isEqualTo("DISCOUNT_MISMATCH");
    }

    @Test
    void paymentFailed_afterCoupon_refundsPointThenRestoresCouponThenReleasesStock() {
        Order order = placeWithCoupon();
        reply(order, STOCK_RESERVED);
        reply(order, SagaEventType.COUPON_USED);
        reply(order, POINT_USED);
        submit(order);

        reply(order, PAYMENT_FAILED);
        reply(order, POINT_REFUNDED);
        reply(order, SagaEventType.COUPON_RESTORED);
        reply(order, STOCK_RELEASED);

        assertThat(sent.log).endsWith(
                "refundPoint:" + order.id(),
                "restoreCoupon:" + order.id(),
                "releaseStock:" + order.id(),
                "cancelled:" + order.id());
    }

    @Test
    void sameIdempotencyKey_differentCoupon_isRejected() {
        PlaceOrderCommand.Line line = new PlaceOrderCommand.Line(pid(10), 2, 1_000L);
        service.placeOrder(new PlaceOrderCommand(uid(1), List.of(line), 0L, "k-c", false, COUPON, 1_000L));

        assertThatThrownBy(() -> service.placeOrder(
                new PlaceOrderCommand(uid(1), List.of(line), 0L, "k-c", false, COUPON, 900L)))
                .isInstanceOf(IdempotencyKeyReusedException.class);
        assertThatThrownBy(() -> service.placeOrder(new PlaceOrderCommand(uid(1), List.of(line), 0L, "k-c")))
                .isInstanceOf(IdempotencyKeyReusedException.class);
        assertThat(service.placeOrder(
                new PlaceOrderCommand(uid(1), List.of(line), 0L, "k-c", false, COUPON, 1_000L)).created()).isFalse();
    }

    @Test
    void stockReservationFailed_cancelsImmediately() {
        Order order = place(uid(1), 0L);

        reply(order, STOCK_RESERVATION_FAILED);

        assertThat(sent.log).containsExactly("reserveStock:" + order.id(), "cancelled:" + order.id());
        assertThat(orders.store.get(order.id()).status()).isEqualTo(OrderStatus.CANCELLED);
    }

    @Test
    void redeliveredReply_isSkippedBeforeTouchingSaga() {
        Order order = place(uid(1), 0L);
        UUID messageId = UUID.randomUUID();
        SagaReplyCommand reserved = SagaReplyCommand.of(order.id(), STOCK_RESERVED);

        service.handle(messageId, reserved);
        int before = sent.log.size();
        service.handle(messageId, reserved);

        assertThat(sent.log).hasSize(before);
        assertThat(sagas.updates).isEqualTo(1);
        assertThat(processed.ids).containsExactly(messageId);
    }

    @Test
    void duplicateAndLateReplies_doNotSendAnything() {
        Order order = place(uid(1), 0L);
        reply(order, STOCK_RESERVED);
        int before = sent.log.size();

        reply(order, STOCK_RESERVED);
        reply(order, POINT_REFUNDED);
        reply(order, STOCK_RELEASED);

        assertThat(sent.log).hasSize(before);
        assertThat(sagas.updates).isEqualTo(1);
    }

    @Test
    void replyForUnknownOrder_isIgnored() {
        service.handle(UUID.randomUUID(), SagaReplyCommand.of(UUID.randomUUID(), STOCK_RESERVED));

        assertThat(sent.log).isEmpty();
    }

    @Test
    void getSaga_onlyOwner() {
        Order order = place(uid(1), 0L);

        assertThat(service.getSaga(new GetOrderQuery(order.id(), uid(1))).state()).isEqualTo(SagaState.RESERVING_STOCK);
        assertThatThrownBy(() -> service.getSaga(new GetOrderQuery(order.id(), uid(2))))
                .isInstanceOf(SagaNotFoundException.class);
    }

    @Test
    void getOrder_hidesOtherUsersOrder() {
        Order order = place(uid(1), 0L);

        assertThat(service.getOrder(new GetOrderQuery(order.id(), uid(1))).id()).isEqualTo(order.id());
        assertThatThrownBy(() -> service.getOrder(new GetOrderQuery(order.id(), uid(2))))
                .isInstanceOf(OrderNotFoundException.class);
    }

    // ADR 0043: 결제 인증 받기
    @Test
    void submitPayment_onlyOwner_otherUserGetsNotFound_andNothingSent() {
        Order order = place(uid(1), 0L);
        reply(order, STOCK_RESERVED);
        int before = sent.log.size();
        int updates = sagas.updates;

        assertThatThrownBy(() -> submit(order, uid(2), "pk-1")).isInstanceOf(OrderNotFoundException.class);
        assertThatThrownBy(() -> service.submitPayment(new SubmitPaymentCommand(UUID.randomUUID(), uid(1), "pk-1",
                2_500L))).isInstanceOf(OrderNotFoundException.class);

        assertThat(sent.log).hasSize(before);
        assertThat(sagas.updates).isEqualTo(updates);
        assertThat(sagas.store.get(order.id()).state()).isEqualTo(SagaState.AWAITING_PAYMENT);
    }

    @Test
    void submitPayment_movesToPaying_andSendsPayWithKey_thenDuplicateReturnsFalseWithoutSecondPay() {
        Order order = place(uid(1), 0L);
        reply(order, STOCK_RESERVED);

        assertThat(submit(order)).isTrue();

        OrderSaga saga = sagas.store.get(order.id());
        assertThat(saga.state()).isEqualTo(SagaState.PAYING);
        assertThat(saga.paymentKey()).isEqualTo("pk-1");
        assertThat(saga.awaitingPaymentEndedAt()).contains(NOW);
        assertThat(sent.log).last().isEqualTo("pay:" + order.id() + ":" + uid(1) + ":2500:pk-1");
        int before = sent.log.size();
        int updates = sagas.updates;

        // 새로고침으로 같은 결제 인증이 다시 와도 Pay 를 다시 보내지 않는다
        assertThat(submit(order)).isFalse();

        assertThat(sent.log).hasSize(before);
        assertThat(sagas.updates).isEqualTo(updates);
    }

    @Test
    void submitPayment_conflicts_doNotSendPay() {
        Order order = place(uid(1), 0L);

        // 아직 재고 예약 중
        assertThatThrownBy(() -> submit(order))
                .isInstanceOfSatisfying(PaymentConflictException.class,
                        e -> assertThat(e.code()).isEqualTo(PaymentConflictException.Code.NOT_AWAITING_PAYMENT));
        reply(order, STOCK_RESERVED);
        // 금액이 다름
        assertThatThrownBy(() -> service.submitPayment(new SubmitPaymentCommand(order.id(), uid(1), "pk-1", 2_499L)))
                .isInstanceOfSatisfying(PaymentConflictException.class,
                        e -> assertThat(e.code()).isEqualTo(PaymentConflictException.Code.AMOUNT_MISMATCH));
        submit(order);
        // 다른 결제 인증
        assertThatThrownBy(() -> submit(order, uid(1), "pk-2"))
                .isInstanceOfSatisfying(PaymentConflictException.class,
                        e -> assertThat(e.code()).isEqualTo(PaymentConflictException.Code.PAYMENT_KEY_MISMATCH));

        assertThat(sent.log).filteredOn(l -> l.startsWith("pay:")).hasSize(1);
    }

    static class InMemoryOrders implements LoadOrderPort, SaveOrderPort {

        final Map<UUID, Order> store = new HashMap<>();

        @Override
        public Optional<Order> findById(UUID orderId) {
            return Optional.ofNullable(store.get(orderId)).map(InMemoryOrders::copy);
        }

        @Override
        public void insert(Order order) {
            store.put(order.id(), copy(order));
        }

        @Override
        public void update(Order order) {
            store.put(order.id(), copy(order));
        }

        private static Order copy(Order o) {
            return Order.restore(o.id(), o.userId(), o.lines(), o.pointAmount(), o.userCouponId(), o.couponDiscount(),
                    o.status(), o.cancelReason(), o.cancelRequestedAt(), o.completedAt(), o.cancellations(),
                    o.createdAt(), o.updatedAt());
        }
    }

    static class InMemorySagas implements OrderSagaPort {

        final Map<UUID, OrderSaga> store = new HashMap<>();
        int updates;

        @Override
        public Optional<OrderSaga> findByOrderId(UUID orderId) {
            return Optional.ofNullable(store.get(orderId)).map(InMemorySagas::copy);
        }

        @Override
        public Optional<OrderSaga> findByOrderIdForUpdate(UUID orderId) {
            return findByOrderId(orderId);
        }

        @Override
        public List<com.klmin.commerce.orderservice.order.application.port.in.StuckSagaResult> findStuckSagas(
                Instant updatedBefore, Instant awaitingPaymentBefore, int limit) {
            return store.values().stream()
                    .filter(s -> !s.state().isFinished() && !s.updatedAt().isAfter(
                            s.state().isAwaitingUser() ? awaitingPaymentBefore : updatedBefore))
                    .sorted(java.util.Comparator.comparing(OrderSaga::updatedAt))
                    .limit(limit)
                    .map(s -> new com.klmin.commerce.orderservice.order.application.port.in.StuckSagaResult(
                            s.orderId(), null))
                    .toList();
        }

        @Override
        public void insert(OrderSaga saga) {
            store.put(saga.orderId(), copy(saga));
        }

        @Override
        public void update(OrderSaga saga) {
            store.put(saga.orderId(), copy(saga));
            updates++;
        }

        private static OrderSaga copy(OrderSaga s) {
            return OrderSaga.restore(s.orderId(), s.userId(), s.pointAmount(), s.paidAmount(), s.couponDiscount(),
                    s.state(), s.pointUsed(), s.couponUsed(), s.failureReason(), s.stepResends(), s.cancelRequested(),
                    s.afterCompletion(), s.currentCancel(), s.paymentKey(), s.history(), s.createdAt(),
                    s.updatedAt());
        }
    }

    static class Recording implements SagaCommandPort, OrderEventPort {

        final List<String> log = new ArrayList<>();

        @Override
        public void reserveStock(Order order) {
            log.add("reserveStock:" + order.id());
        }

        @Override
        public void releaseStock(UUID orderId) {
            log.add("releaseStock:" + orderId);
        }

        @Override
        public void returnStock(UUID orderId) {
            log.add("returnStock:" + orderId);
        }

        @Override
        public void usePoint(UUID orderId, UserId userId, Points amount) {
            log.add("usePoint:" + orderId + ":" + userId.value() + ":" + amount.value());
        }

        @Override
        public void refundPoint(UUID orderId) {
            log.add("refundPoint:" + orderId);
        }

        @Override
        public void useCoupon(Order order) {
            log.add("useCoupon:" + order.id() + ":" + order.userCouponId() + ":" + order.couponDiscount().value()
                    + ":" + order.totalAmount().value());
        }

        @Override
        public void restoreCoupon(UUID orderId) {
            log.add("restoreCoupon:" + orderId);
        }

        @Override
        public void pay(UUID orderId, UserId userId, Money amount, String paymentKey) {
            log.add("pay:" + orderId + ":" + userId.value() + ":" + amount.value() + ":" + paymentKey);
        }

        @Override
        public void cancelPayment(UUID orderId, UserId userId, Money amount) {
            log.add("cancelPayment:" + orderId + ":" + userId.value() + ":" + amount.value());
        }

        @Override
        public void refundPaymentPartially(UUID orderId, UUID cancellationId, Money amount) {
            log.add("refundPaymentPartially:" + cancellationId + ":" + amount.value());
        }

        @Override
        public void refundPointPartially(UUID orderId, UUID cancellationId, Points amount) {
            log.add("refundPointPartially:" + cancellationId + ":" + amount.value());
        }

        @Override
        public void returnStockLines(UUID orderId, UUID cancellationId,
                                     List<com.klmin.commerce.orderservice.order.domain.ProductId> productIds) {
            log.add("returnStockLines:" + cancellationId + ":"
                    + productIds.stream().map(p -> p.value().toString()).toList());
        }

        @Override
        public void orderPartiallyCancelled(Order order,
                                            com.klmin.commerce.orderservice.order.domain.OrderCancellation c) {
            log.add("partiallyCancelled:" + c.id() + ":" + c.refundAmount().value() + ":" + c.refundPoint().value());
        }

        @Override
        public void orderCompleted(Order order) {
            log.add("completed:" + order.id());
        }

        @Override
        public void orderCancelled(Order order, boolean afterCompletion) {
            log.add("cancelled:" + order.id() + (afterCompletion ? ":afterCompletion" : ""));
        }
    }
}
