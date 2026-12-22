package com.klmin.commerce.orderservice.order.domain;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static com.klmin.commerce.orderservice.TestProductIds.pid;
import static com.klmin.commerce.orderservice.TestUserIds.uid;
import static com.klmin.commerce.orderservice.order.domain.SagaEventType.PAYMENT_APPROVED;
import static com.klmin.commerce.orderservice.order.domain.SagaEventType.PAYMENT_PARTIALLY_REFUNDED;
import static com.klmin.commerce.orderservice.order.domain.SagaEventType.POINT_PARTIALLY_REFUNDED;
import static com.klmin.commerce.orderservice.order.domain.SagaEventType.POINT_USED;
import static com.klmin.commerce.orderservice.order.domain.SagaEventType.STOCK_LINES_RETURNED;
import static com.klmin.commerce.orderservice.order.domain.SagaEventType.STOCK_RESERVED;
import static com.klmin.commerce.orderservice.order.domain.SagaEventType.STOCK_RETURNED;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** 부분 취소 단계 (ADR 0024): 결제 부분 환불 → 포인트 부분 환불 → 줄 단위 재고 반환, 취소 건 id 로 늦은 응답을 거른다 */
class OrderSagaPartialCancelTest {

    private static final Instant T0 = Instant.parse("2026-12-01T00:00:00Z");
    private static final Instant T1 = T0.plusSeconds(1);
    private static final SagaTimeoutPolicy POLICY = new SagaTimeoutPolicy(Duration.ofSeconds(30), 2, 3);
    private static final UUID C1 = UUID.fromString("01900000-0000-7000-8000-0000000000c1");
    private static final UUID C2 = UUID.fromString("01900000-0000-7000-8000-0000000000c2");

    /** 합계 10,000, 포인트 3,000 사용. 완료 상태 */
    private static OrderSaga completed() {
        Order order = Order.place(UUID.randomUUID(), UserId.of(uid(1)), List.of(OrderLine.of(pid(10), 2, 5_000L)),
                Points.of(3_000L), T0);
        OrderSaga saga = OrderSaga.start(order, T0);
        saga.handle(STOCK_RESERVED, null, T0);
        saga.handle(POINT_USED, null, T0);
        saga.submitPayment("pk-1", saga.paidAmount(), T0);
        saga.handle(PAYMENT_APPROVED, null, T0);
        assertThat(saga.state()).isEqualTo(SagaState.COMPLETED);
        return saga;
    }

    @Test
    void cashThenPointThenStock_thenBackToCompleted() {
        OrderSaga saga = completed();

        assertThat(saga.startPartialCancel(C1, Money.of(700L), Points.of(300L), false, T1))
                .isEqualTo(new SagaAction.RefundPaymentPartially(C1, Money.of(700L)));
        assertThat(saga.state()).isEqualTo(SagaState.PARTIAL_REFUNDING_PAYMENT);
        assertThat(saga.handle(PAYMENT_PARTIALLY_REFUNDED, null, C1, T1))
                .isEqualTo(new SagaAction.RefundPointPartially(C1, Points.of(300L)));
        assertThat(saga.handle(POINT_PARTIALLY_REFUNDED, null, C1, T1))
                .isEqualTo(new SagaAction.ReturnStockLines(C1));
        assertThat(saga.handle(STOCK_LINES_RETURNED, null, C1, T1))
                .isEqualTo(new SagaAction.FinishPartialCancel(C1, false));

        assertThat(saga.state()).isEqualTo(SagaState.COMPLETED);
        assertThat(saga.currentCancel()).isNull();
        assertThat(saga.cancelRequested()).isFalse();
        assertThat(saga.history()).extracting(SagaHistoryEntry::event).endsWith(
                OrderSaga.PARTIAL_CANCEL_REQUESTED, "PAYMENT_PARTIALLY_REFUNDED", "POINT_PARTIALLY_REFUNDED",
                "STOCK_LINES_RETURNED");
        // 타임라인에 취소 건 id 가 남는다
        assertThat(saga.history().getLast().reason()).isEqualTo("cancellationId=" + C1);
    }

    @Test
    void zeroCash_skipsPayment_zeroPoint_skipsPoint() {
        OrderSaga pointOnly = completed();
        assertThat(pointOnly.startPartialCancel(C1, Money.ZERO, Points.of(300L), false, T1))
                .isEqualTo(new SagaAction.RefundPointPartially(C1, Points.of(300L)));
        assertThat(pointOnly.state()).isEqualTo(SagaState.PARTIAL_REFUNDING_POINT);

        OrderSaga cashOnly = completed();
        cashOnly.startPartialCancel(C1, Money.of(500L), Points.ZERO, false, T1);
        assertThat(cashOnly.handle(PAYMENT_PARTIALLY_REFUNDED, null, C1, T1))
                .isEqualTo(new SagaAction.ReturnStockLines(C1));

        OrderSaga free = completed();
        assertThat(free.startPartialCancel(C1, Money.ZERO, Points.ZERO, false, T1))
                .isEqualTo(new SagaAction.ReturnStockLines(C1));
        assertThat(free.state()).isEqualTo(SagaState.PARTIAL_RETURNING_STOCK);
    }

    // 다른 취소 건의 응답(늦게 온 앞 취소), 취소 건 id 가 없는 응답, 단계가 맞지 않는 응답은 무시한다
    @Test
    void replyOfOtherCancellation_isIgnored() {
        OrderSaga saga = completed();
        saga.startPartialCancel(C2, Money.of(100L), Points.of(100L), false, T1);
        int historySize = saga.history().size();

        assertThat(saga.handle(PAYMENT_PARTIALLY_REFUNDED, null, C1, T1)).isEqualTo(new SagaAction.Ignore());
        assertThat(saga.handle(PAYMENT_PARTIALLY_REFUNDED, null, T1)).isEqualTo(new SagaAction.Ignore());
        assertThat(saga.handle(STOCK_LINES_RETURNED, null, C2, T1)).isEqualTo(new SagaAction.Ignore());
        assertThat(saga.handle(STOCK_RETURNED, null, C2, T1)).isEqualTo(new SagaAction.Ignore());

        assertThat(saga.state()).isEqualTo(SagaState.PARTIAL_REFUNDING_PAYMENT);
        assertThat(saga.history()).hasSize(historySize);
    }

    // 완료 상태의 Saga 에 온 부분 취소 응답(끝난 취소 건의 중복)도 무시한다
    @Test
    void partialReplyAfterFinish_isIgnored() {
        OrderSaga saga = completed();
        saga.startPartialCancel(C1, Money.ZERO, Points.ZERO, false, T1);
        saga.handle(STOCK_LINES_RETURNED, null, C1, T1);

        assertThat(saga.handle(STOCK_LINES_RETURNED, null, C1, T1)).isEqualTo(new SagaAction.Ignore());
        assertThat(saga.state()).isEqualTo(SagaState.COMPLETED);
    }

    @Test
    void cancelsRest_endsCancelledAfterCompletion() {
        OrderSaga saga = completed();
        saga.startPartialCancel(C1, Money.ZERO, Points.ZERO, true, T1);

        assertThat(saga.handle(STOCK_LINES_RETURNED, null, C1, T1))
                .isEqualTo(new SagaAction.FinishPartialCancel(C1, true));
        assertThat(saga.state()).isEqualTo(SagaState.CANCELLED);
        assertThat(saga.cancelRequested()).isTrue();
        assertThat(saga.afterCompletion()).isTrue();
        assertThat(saga.failureReason()).isEqualTo(OrderSaga.USER_CANCEL_REASON);
        assertThat(saga.currentCancel()).isNull();
    }

    @Test
    void onlyFromCompleted_andOneAtATime() {
        OrderSaga saga = completed();
        saga.startPartialCancel(C1, Money.of(100L), Points.ZERO, false, T1);

        assertThatThrownBy(() -> saga.startPartialCancel(C2, Money.of(100L), Points.ZERO, false, T1))
                .isInstanceOf(CancellationConflictException.class);

        Order order = Order.place(UUID.randomUUID(), UserId.of(uid(1)), List.of(OrderLine.of(pid(10), 1, 100L)),
                Points.ZERO, T0);
        OrderSaga running = OrderSaga.start(order, T0);
        assertThatThrownBy(() -> running.startPartialCancel(C1, Money.ZERO, Points.ZERO, false, T1))
                .isInstanceOf(CancellationConflictException.class);
    }

    // 부분 취소 단계는 보상 단계라 포기하지 않고 같은 커맨드(같은 취소 건·금액)를 계속 다시 보낸다
    @Test
    void timeout_resendsSameCommandForever() {
        OrderSaga saga = completed();
        saga.startPartialCancel(C1, Money.of(700L), Points.of(300L), false, T1);
        Instant now = T1;
        for (int i = 0; i < 5; i++) {
            now = now.plus(POLICY.stepTimeout());
            assertThat(saga.onTimeout(now, POLICY)).isEqualTo(new SagaAction.RefundPaymentPartially(C1, Money.of(700L)));
        }
        saga.handle(PAYMENT_PARTIALLY_REFUNDED, null, C1, now);
        assertThat(saga.onTimeout(now.plus(POLICY.stepTimeout()), POLICY))
                .isEqualTo(new SagaAction.RefundPointPartially(C1, Points.of(300L)));
        saga.handle(POINT_PARTIALLY_REFUNDED, null, C1, now);
        assertThat(saga.onTimeout(now.plus(POLICY.stepTimeout()), POLICY))
                .isEqualTo(new SagaAction.ReturnStockLines(C1));
        assertThat(saga.state()).isEqualTo(SagaState.PARTIAL_RETURNING_STOCK);
    }

    // 저장소에서 복원해도 처리 중인 취소 건이 그대로다
    @Test
    void restore_keepsCurrentCancel() {
        OrderSaga saga = completed();
        saga.startPartialCancel(C1, Money.of(700L), Points.of(300L), true, T1);

        OrderSaga restored = OrderSaga.restore(saga.orderId(), saga.userId(), saga.pointAmount(), saga.paidAmount(),
                saga.state(), saga.pointUsed(), saga.failureReason(), saga.stepResends(), saga.cancelRequested(),
                saga.afterCompletion(), saga.currentCancel(), saga.history(), saga.createdAt(), saga.updatedAt());

        assertThat(restored.currentCancel())
                .isEqualTo(new OrderSaga.PartialCancel(C1, Money.of(700L), Points.of(300L), true));
        assertThatThrownBy(() -> OrderSaga.restore(saga.orderId(), saga.userId(), saga.pointAmount(),
                saga.paidAmount(), SagaState.PARTIAL_REFUNDING_POINT, true, null, 0, false, false, saga.history(),
                T0, T0)).isInstanceOf(IllegalArgumentException.class);
    }
}
