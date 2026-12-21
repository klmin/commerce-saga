package com.klmin.commerce.orderservice.order.domain;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static com.klmin.commerce.orderservice.TestProductIds.pid;
import static com.klmin.commerce.orderservice.TestUserIds.uid;
import static com.klmin.commerce.orderservice.order.domain.SagaEventType.COUPON_RESTORED;
import static com.klmin.commerce.orderservice.order.domain.SagaEventType.COUPON_USED;
import static com.klmin.commerce.orderservice.order.domain.SagaEventType.COUPON_USE_FAILED;
import static com.klmin.commerce.orderservice.order.domain.SagaEventType.PAYMENT_APPROVED;
import static com.klmin.commerce.orderservice.order.domain.SagaEventType.PAYMENT_CANCELLED;
import static com.klmin.commerce.orderservice.order.domain.SagaEventType.PAYMENT_FAILED;
import static com.klmin.commerce.orderservice.order.domain.SagaEventType.PAYMENT_PARTIALLY_REFUNDED;
import static com.klmin.commerce.orderservice.order.domain.SagaEventType.POINT_PARTIALLY_REFUNDED;
import static com.klmin.commerce.orderservice.order.domain.SagaEventType.POINT_REFUNDED;
import static com.klmin.commerce.orderservice.order.domain.SagaEventType.POINT_USED;
import static com.klmin.commerce.orderservice.order.domain.SagaEventType.STOCK_LINES_RETURNED;
import static com.klmin.commerce.orderservice.order.domain.SagaEventType.STOCK_RELEASED;
import static com.klmin.commerce.orderservice.order.domain.SagaEventType.STOCK_RESERVED;
import static org.assertj.core.api.Assertions.assertThat;

/** 쿠폰 사용 단계 (ADR 0028): 재고 다음·포인트 앞, 보상은 포인트 다음·재고 앞, 완료 후 전체 취소에서만 복원 */
class OrderSagaCouponTest {

    private static final Instant T0 = Instant.parse("2026-12-07T00:00:00Z");
    private static final SagaTimeoutPolicy POLICY = new SagaTimeoutPolicy(Duration.ofSeconds(30), 2, 3);
    private static final UUID COUPON = UUID.fromString("01900000-0000-7000-8009-000000000001");
    private static final UUID C1 = UUID.fromString("01900000-0000-7000-8000-0000000000c1");

    /** 합계 10,000, 쿠폰 3,000, 포인트 pointAmount, 결제 나머지 */
    private static OrderSaga start(long pointAmount) {
        Order order = Order.place(UUID.randomUUID(), UserId.of(uid(1)), List.of(OrderLine.of(pid(10), 2, 5_000L)),
                Points.of(pointAmount), COUPON, Money.of(3_000L), T0);
        return OrderSaga.start(order, T0);
    }

    /** 결제 인증 대기에서 결제 인증을 받아 결제 단계로 (ADR 0043) */
    private static SagaAction submit(OrderSaga saga) {
        return saga.submitPayment("pk-1", saga.paidAmount(), T0);
    }

    @Test
    void forward_stockThenCouponThenPointThenPay() {
        OrderSaga saga = start(1_000L);

        assertThat(saga.handle(STOCK_RESERVED, null, T0)).isEqualTo(new SagaAction.UseCoupon());
        assertThat(saga.state()).isEqualTo(SagaState.USING_COUPON);
        assertThat(saga.handle(COUPON_USED, null, T0)).isEqualTo(new SagaAction.UsePoint(Points.of(1_000L)));
        assertThat(saga.couponUsed()).isTrue();
        assertThat(saga.handle(POINT_USED, null, T0)).isEqualTo(new SagaAction.AwaitPayment());
        assertThat(submit(saga)).isEqualTo(new SagaAction.Pay(Money.of(6_000L), "pk-1"));
        assertThat(saga.handle(PAYMENT_APPROVED, null, T0)).isEqualTo(new SagaAction.Complete());
        // 늦게 온 같은 응답은 무시
        assertThat(saga.handle(COUPON_USED, null, T0)).isEqualTo(new SagaAction.Ignore());
    }

    @Test
    void noCoupon_skipsCouponStep() {
        Order order = Order.place(UUID.randomUUID(), UserId.of(uid(1)), List.of(OrderLine.of(pid(10), 1, 5_000L)),
                Points.ZERO, T0);
        OrderSaga saga = OrderSaga.start(order, T0);

        assertThat(saga.handle(STOCK_RESERVED, null, T0)).isEqualTo(new SagaAction.AwaitPayment());
        assertThat(submit(saga)).isEqualTo(new SagaAction.Pay(Money.of(5_000L), "pk-1"));
    }

    @Test
    void couponOnly_skipsPoint_andZeroPayment_completesAfterCoupon() {
        Order order = Order.place(UUID.randomUUID(), UserId.of(uid(1)), List.of(OrderLine.of(pid(10), 1, 3_000L)),
                Points.ZERO, COUPON, Money.of(3_000L), T0);
        OrderSaga saga = OrderSaga.start(order, T0);
        saga.handle(STOCK_RESERVED, null, T0);

        assertThat(saga.handle(COUPON_USED, null, T0)).isEqualTo(new SagaAction.Complete());
    }

    @Test
    void couponUseFailed_releasesStockOnly() {
        OrderSaga saga = start(1_000L);
        saga.handle(STOCK_RESERVED, null, T0);

        assertThat(saga.handle(COUPON_USE_FAILED, "DISCOUNT_MISMATCH", T0)).isEqualTo(new SagaAction.ReleaseStock());
        assertThat(saga.handle(STOCK_RELEASED, null, T0))
                .isEqualTo(new SagaAction.Cancel("DISCOUNT_MISMATCH", false));
        assertThat(saga.failureReason()).isEqualTo("DISCOUNT_MISMATCH");
    }

    @Test
    void paymentFailed_refundsPointThenRestoresCouponThenReleasesStock() {
        OrderSaga saga = start(1_000L);
        saga.handle(STOCK_RESERVED, null, T0);
        saga.handle(COUPON_USED, null, T0);
        saga.handle(POINT_USED, null, T0);
        submit(saga);

        assertThat(saga.handle(PAYMENT_FAILED, "PG 거절", T0)).isEqualTo(new SagaAction.RefundPoint());
        assertThat(saga.handle(POINT_REFUNDED, null, T0)).isEqualTo(new SagaAction.RestoreCoupon());
        assertThat(saga.state()).isEqualTo(SagaState.RESTORING_COUPON);
        assertThat(saga.handle(COUPON_RESTORED, null, T0)).isEqualTo(new SagaAction.ReleaseStock());
        assertThat(saga.handle(STOCK_RELEASED, null, T0)).isEqualTo(new SagaAction.Cancel("PG 거절", false));
    }

    @Test
    void paymentFailed_withoutPoint_restoresCouponFirst() {
        OrderSaga saga = start(0L);
        saga.handle(STOCK_RESERVED, null, T0);
        assertThat(saga.handle(COUPON_USED, null, T0)).isEqualTo(new SagaAction.AwaitPayment());
        assertThat(submit(saga)).isEqualTo(new SagaAction.Pay(Money.of(7_000L), "pk-1"));

        assertThat(saga.handle(PAYMENT_FAILED, "PG 거절", T0)).isEqualTo(new SagaAction.RestoreCoupon());
    }

    @Test
    void cancelRequestedDuringCouponStep_compensatesOnCouponUsed() {
        OrderSaga saga = start(1_000L);
        saga.handle(STOCK_RESERVED, null, T0);
        saga.requestCancel(T0);

        assertThat(saga.handle(COUPON_USED, null, T0)).isEqualTo(new SagaAction.RestoreCoupon());
        assertThat(saga.handle(COUPON_RESTORED, null, T0)).isEqualTo(new SagaAction.ReleaseStock());
        assertThat(saga.failureReason()).isEqualTo(OrderSaga.USER_CANCEL_REASON);
    }

    @Test
    void couponStepTimeout_resendsThenGivesUpThroughRestore_andIgnoresLateCouponUsed() {
        OrderSaga saga = start(1_000L);
        saga.handle(STOCK_RESERVED, null, T0);

        Instant t = T0;
        for (int i = 0; i < POLICY.maxResends(); i++) {
            t = t.plus(POLICY.stepTimeout());
            assertThat(saga.onTimeout(t, POLICY)).isEqualTo(new SagaAction.UseCoupon());
        }
        t = t.plus(POLICY.stepTimeout());
        // 응답을 못 받았어도 쿠폰 복원을 지난다: 사용이 커밋됐는데 응답만 늦었을 수 있다
        assertThat(saga.onTimeout(t, POLICY)).isEqualTo(new SagaAction.RestoreCoupon());
        assertThat(saga.state()).isEqualTo(SagaState.RESTORING_COUPON);
        assertThat(saga.couponUsed()).isFalse();

        assertThat(saga.handle(COUPON_USED, null, t)).isEqualTo(new SagaAction.Ignore());
        // 보상은 포기하지 않고 계속 다시 보낸다
        t = t.plus(POLICY.stepTimeout()).plus(POLICY.stepTimeout());
        assertThat(saga.onTimeout(t, POLICY)).isEqualTo(new SagaAction.RestoreCoupon());
        assertThat(saga.handle(COUPON_RESTORED, null, t)).isEqualTo(new SagaAction.ReleaseStock());
    }

    @Test
    void pointStepTimeout_refundsPointThenRestoresUsedCoupon() {
        OrderSaga saga = start(1_000L);
        saga.handle(STOCK_RESERVED, null, T0);
        saga.handle(COUPON_USED, null, T0);

        Instant t = T0;
        for (int i = 0; i <= POLICY.maxResends(); i++) {
            t = t.plus(POLICY.stepTimeout());
            saga.onTimeout(t, POLICY);
        }
        assertThat(saga.state()).isEqualTo(SagaState.REFUNDING_POINT);
        assertThat(saga.handle(POINT_REFUNDED, null, t)).isEqualTo(new SagaAction.RestoreCoupon());
    }

    @Test
    void paymentGiveUp_cancelsPaymentThenPointThenCoupon() {
        OrderSaga saga = start(1_000L);
        saga.handle(STOCK_RESERVED, null, T0);
        saga.handle(COUPON_USED, null, T0);
        saga.handle(POINT_USED, null, T0);
        submit(saga);
        Instant t = T0;
        for (int i = 0; i <= POLICY.maxPaymentResends(); i++) {
            t = t.plus(POLICY.stepTimeout());
            saga.onTimeout(t, POLICY);
        }
        assertThat(saga.state()).isEqualTo(SagaState.CANCELLING_PAYMENT);
        assertThat(saga.handle(PAYMENT_CANCELLED, null, t)).isEqualTo(new SagaAction.RefundPoint());
        assertThat(saga.handle(POINT_REFUNDED, null, t)).isEqualTo(new SagaAction.RestoreCoupon());
    }

    private static OrderSaga completed() {
        OrderSaga saga = start(1_000L);
        saga.handle(STOCK_RESERVED, null, T0);
        saga.handle(COUPON_USED, null, T0);
        saga.handle(POINT_USED, null, T0);
        submit(saga);
        saga.handle(PAYMENT_APPROVED, null, T0);
        assertThat(saga.state()).isEqualTo(SagaState.COMPLETED);
        return saga;
    }

    @Test
    void lastCancellation_restoresCoupon_beforeReturningStock_replyWithoutCancellationId() {
        OrderSaga saga = completed();
        saga.startPartialCancel(C1, Money.of(6_000L), Points.of(1_000L), true, T0);
        saga.handle(PAYMENT_PARTIALLY_REFUNDED, null, C1, T0);

        assertThat(saga.handle(POINT_PARTIALLY_REFUNDED, null, C1, T0)).isEqualTo(new SagaAction.RestoreCoupon());
        assertThat(saga.state()).isEqualTo(SagaState.PARTIAL_RESTORING_COUPON);
        // CouponRestored 에는 취소 건 id 가 없다
        assertThat(saga.handle(COUPON_RESTORED, null, null, T0)).isEqualTo(new SagaAction.ReturnStockLines(C1));
        assertThat(saga.handle(STOCK_LINES_RETURNED, null, C1, T0))
                .isEqualTo(new SagaAction.FinishPartialCancel(C1, true));
        assertThat(saga.state()).isEqualTo(SagaState.CANCELLED);
    }

    @Test
    void lastCancellation_couponRestoreTimeout_resendsRestoreCoupon() {
        OrderSaga saga = completed();
        saga.startPartialCancel(C1, Money.ZERO, Points.ZERO, true, T0);
        assertThat(saga.state()).isEqualTo(SagaState.PARTIAL_RESTORING_COUPON);

        assertThat(saga.onTimeout(T0.plus(POLICY.stepTimeout()), POLICY)).isEqualTo(new SagaAction.RestoreCoupon());
    }

    @Test
    void partialCancel_keepsCoupon() {
        OrderSaga saga = completed();
        saga.startPartialCancel(C1, Money.of(1_000L), Points.ZERO, false, T0);

        assertThat(saga.handle(PAYMENT_PARTIALLY_REFUNDED, null, C1, T0))
                .isEqualTo(new SagaAction.ReturnStockLines(C1));
    }

    @Test
    void lastCancellation_withoutCoupon_skipsRestore() {
        Order order = Order.place(UUID.randomUUID(), UserId.of(uid(1)), List.of(OrderLine.of(pid(10), 1, 5_000L)),
                Points.ZERO, T0);
        OrderSaga saga = OrderSaga.start(order, T0);
        saga.handle(STOCK_RESERVED, null, T0);
        submit(saga);
        saga.handle(PAYMENT_APPROVED, null, T0);
        saga.startPartialCancel(C1, Money.of(5_000L), Points.ZERO, true, T0);

        assertThat(saga.handle(PAYMENT_PARTIALLY_REFUNDED, null, C1, T0))
                .isEqualTo(new SagaAction.ReturnStockLines(C1));
    }
}
