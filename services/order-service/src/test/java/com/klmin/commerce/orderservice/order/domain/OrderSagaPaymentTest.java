package com.klmin.commerce.orderservice.order.domain;

import com.klmin.commerce.orderservice.common.error.DomainValidationException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static com.klmin.commerce.orderservice.TestProductIds.pid;
import static com.klmin.commerce.orderservice.TestUserIds.uid;
import static com.klmin.commerce.orderservice.order.domain.SagaEventType.COUPON_RESTORED;
import static com.klmin.commerce.orderservice.order.domain.SagaEventType.COUPON_USED;
import static com.klmin.commerce.orderservice.order.domain.SagaEventType.PAYMENT_APPROVED;
import static com.klmin.commerce.orderservice.order.domain.SagaEventType.POINT_REFUNDED;
import static com.klmin.commerce.orderservice.order.domain.SagaEventType.POINT_USED;
import static com.klmin.commerce.orderservice.order.domain.SagaEventType.STOCK_RELEASED;
import static com.klmin.commerce.orderservice.order.domain.SagaEventType.STOCK_RESERVED;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** 결제 인증 대기 (ADR 0043): 포인트 다음 사용자의 결제 인증을 기다리고, 받으면 키를 실어 결제, 오지 않으면 역순 보상 */
class OrderSagaPaymentTest {

    private static final Instant T0 = Instant.parse("2026-12-21T00:00:00Z");
    private static final Duration STEP = Duration.ofSeconds(30);
    private static final Duration WAIT = Duration.ofMinutes(10);
    private static final SagaTimeoutPolicy POLICY = new SagaTimeoutPolicy(STEP, 2, 3, WAIT);
    private static final UUID COUPON = UUID.fromString("01900000-0000-7000-8009-000000000001");

    /** 합계 10,000, 포인트 pointAmount, 결제 나머지 */
    private static OrderSaga start(long pointAmount) {
        Order order = Order.place(UUID.randomUUID(), UserId.of(uid(1)), List.of(OrderLine.of(pid(10), 2, 5_000L)),
                Points.of(pointAmount), T0);
        return OrderSaga.start(order, T0);
    }

    /** 합계 10,000, 쿠폰 3,000, 포인트 pointAmount, 결제 나머지 */
    private static OrderSaga startWithCoupon(long pointAmount) {
        Order order = Order.place(UUID.randomUUID(), UserId.of(uid(1)), List.of(OrderLine.of(pid(10), 2, 5_000L)),
                Points.of(pointAmount), COUPON, Money.of(3_000L), T0);
        return OrderSaga.start(order, T0);
    }

    /** 포인트 3,000 을 쓰고 결제 7,000 을 기다리는 Saga (T0 + 1s 에 대기 시작) */
    private static OrderSaga awaiting() {
        OrderSaga saga = start(3_000L);
        saga.handle(STOCK_RESERVED, null, T0);
        saga.handle(POINT_USED, null, T0.plusSeconds(1));
        assertThat(saga.state()).isEqualTo(SagaState.AWAITING_PAYMENT);
        return saga;
    }

    @Test
    void afterPoints_awaitsPayment_withoutCommand() {
        OrderSaga saga = start(3_000L);
        saga.handle(STOCK_RESERVED, null, T0);

        assertThat(saga.handle(POINT_USED, null, T0.plusSeconds(1))).isEqualTo(new SagaAction.AwaitPayment());
        assertThat(saga.state()).isEqualTo(SagaState.AWAITING_PAYMENT);
        assertThat(saga.state().isAwaitingUser()).isTrue();
        assertThat(saga.state().isCompensating()).isFalse();
        assertThat(saga.state().isFinished()).isFalse();
        assertThat(saga.paymentKey()).isNull();
        assertThat(saga.awaitingPaymentEndedAt()).isEmpty();
        assertThat(saga.history().getLast()).isEqualTo(
                new SagaHistoryEntry("POINT_USED", SagaState.AWAITING_PAYMENT, null, T0.plusSeconds(1)));
    }

    @Test
    void paymentDueAt_onlyWhileAwaitingPayment() {
        OrderSaga saga = awaiting();
        assertThat(saga.paymentDueAt(Duration.ofMinutes(10))).contains(T0.plusSeconds(601));

        saga.submitPayment("pk-1", saga.paidAmount(), T0.plusSeconds(2));
        assertThat(saga.paymentDueAt(Duration.ofMinutes(10))).isEmpty();
    }

    @Test
    void zeroCash_skipsAwaitingPayment_andCompletes() {
        OrderSaga saga = start(10_000L);
        saga.handle(STOCK_RESERVED, null, T0);

        assertThat(saga.handle(POINT_USED, null, T0)).isEqualTo(new SagaAction.Complete());
        assertThat(saga.history()).extracting(SagaHistoryEntry::state).doesNotContain(SagaState.AWAITING_PAYMENT);
    }

    @Test
    void submit_movesToPaying_andReturnsPayWithKey_andRecordsHistory() {
        OrderSaga saga = awaiting();
        Instant at = T0.plusSeconds(60);

        assertThat(saga.submitPayment("pk-1", Money.of(7_000L), at)).isEqualTo(new SagaAction.Pay(Money.of(7_000L), "pk-1"));

        assertThat(saga.state()).isEqualTo(SagaState.PAYING);
        assertThat(saga.paymentKey()).isEqualTo("pk-1");
        assertThat(saga.awaitingPaymentEndedAt()).contains(at);
        assertThat(saga.updatedAt()).isEqualTo(at);
        assertThat(saga.stepResends()).isZero();
        assertThat(saga.history().getLast())
                .isEqualTo(new SagaHistoryEntry(OrderSaga.PAYMENT_SUBMITTED, SagaState.PAYING, null, at));

        assertThat(saga.handle(PAYMENT_APPROVED, null, at.plusSeconds(1))).isEqualTo(new SagaAction.Complete());
        assertThat(saga.history()).extracting(SagaHistoryEntry::state).containsExactly(
                SagaState.RESERVING_STOCK, SagaState.USING_POINT, SagaState.AWAITING_PAYMENT, SagaState.PAYING,
                SagaState.COMPLETED);
    }

    @Test
    void sameKeyAgain_isIgnored_inPayingAndAfterCompletion() {
        OrderSaga saga = awaiting();
        saga.submitPayment("pk-1", Money.of(7_000L), T0.plusSeconds(2));
        int historySize = saga.history().size();
        Instant updatedAt = saga.updatedAt();

        assertThat(saga.submitPayment("pk-1", Money.of(7_000L), T0.plusSeconds(3))).isEqualTo(new SagaAction.Ignore());
        assertThat(saga.history()).hasSize(historySize);
        assertThat(saga.updatedAt()).isEqualTo(updatedAt);

        saga.handle(PAYMENT_APPROVED, null, T0.plusSeconds(4));
        assertThat(saga.submitPayment("pk-1", Money.of(7_000L), T0.plusSeconds(5))).isEqualTo(new SagaAction.Ignore());
        assertThat(saga.state()).isEqualTo(SagaState.COMPLETED);
    }

    @Test
    void differentKey_afterSubmit_isConflict() {
        OrderSaga saga = awaiting();
        saga.submitPayment("pk-1", Money.of(7_000L), T0.plusSeconds(2));

        assertThatThrownBy(() -> saga.submitPayment("pk-2", Money.of(7_000L), T0.plusSeconds(3)))
                .isInstanceOfSatisfying(PaymentConflictException.class,
                        e -> assertThat(e.code()).isEqualTo(PaymentConflictException.Code.PAYMENT_KEY_MISMATCH));
        assertThat(saga.paymentKey()).isEqualTo("pk-1");
        assertThat(saga.state()).isEqualTo(SagaState.PAYING);
    }

    @Test
    void earlySubmit_beforeAwaiting_isConflict() {
        OrderSaga saga = start(3_000L);

        assertThatThrownBy(() -> saga.submitPayment("pk-1", Money.of(7_000L), T0))
                .isInstanceOfSatisfying(PaymentConflictException.class,
                        e -> assertThat(e.code()).isEqualTo(PaymentConflictException.Code.NOT_AWAITING_PAYMENT));
        assertThat(saga.state()).isEqualTo(SagaState.RESERVING_STOCK);
        assertThat(saga.paymentKey()).isNull();
        assertThat(saga.history()).hasSize(1);
    }

    @Test
    void amountMismatch_isConflict_andStillAwaiting() {
        OrderSaga saga = awaiting();

        assertThatThrownBy(() -> saga.submitPayment("pk-1", Money.of(6_999L), T0.plusSeconds(2)))
                .isInstanceOfSatisfying(PaymentConflictException.class,
                        e -> assertThat(e.code()).isEqualTo(PaymentConflictException.Code.AMOUNT_MISMATCH));
        assertThat(saga.state()).isEqualTo(SagaState.AWAITING_PAYMENT);
        assertThat(saga.paymentKey()).isNull();

        // 맞는 금액으로 다시 보내면 받는다
        assertThat(saga.submitPayment("pk-1", Money.of(7_000L), T0.plusSeconds(3)))
                .isEqualTo(new SagaAction.Pay(Money.of(7_000L), "pk-1"));
    }

    @Test
    void blankOrTooLongKey_isValidationError() {
        OrderSaga saga = awaiting();

        assertThatThrownBy(() -> saga.submitPayment(null, Money.of(7_000L), T0))
                .isInstanceOf(DomainValidationException.class);
        assertThatThrownBy(() -> saga.submitPayment(" ", Money.of(7_000L), T0))
                .isInstanceOf(DomainValidationException.class);
        assertThatThrownBy(() -> saga.submitPayment("k".repeat(OrderSaga.PAYMENT_KEY_MAX_LENGTH + 1), Money.of(7_000L), T0))
                .isInstanceOf(DomainValidationException.class);
        assertThat(saga.state()).isEqualTo(SagaState.AWAITING_PAYMENT);

        String longest = "k".repeat(OrderSaga.PAYMENT_KEY_MAX_LENGTH);
        assertThat(saga.submitPayment(longest, Money.of(7_000L), T0.plusSeconds(2)))
                .isEqualTo(new SagaAction.Pay(Money.of(7_000L), longest));
    }

    @ParameterizedTest
    @EnumSource(SagaEventType.class)
    void repliesWhileAwaiting_areIgnored(SagaEventType event) {
        OrderSaga saga = awaiting();
        int historySize = saga.history().size();

        assertThat(saga.handle(event, "late", T0.plusSeconds(5))).isEqualTo(new SagaAction.Ignore());
        assertThat(saga.state()).isEqualTo(SagaState.AWAITING_PAYMENT);
        assertThat(saga.history()).hasSize(historySize);
    }

    @Test
    void payingResend_carriesStoredKey() {
        OrderSaga saga = awaiting();
        saga.submitPayment("pk-1", Money.of(7_000L), T0.plusSeconds(2));

        assertThat(saga.onTimeout(saga.updatedAt().plus(STEP), POLICY))
                .isEqualTo(new SagaAction.Pay(Money.of(7_000L), "pk-1"));
        assertThat(saga.history().getLast().event()).isEqualTo(OrderSaga.TIMEOUT_RESEND);
    }

    @Test
    void payingResend_survivesRestore() {
        OrderSaga saga = awaiting();
        saga.submitPayment("pk-1", Money.of(7_000L), T0.plusSeconds(2));

        OrderSaga restored = OrderSaga.restore(saga.orderId(), saga.userId(), saga.pointAmount(), saga.paidAmount(),
                saga.couponDiscount(), saga.state(), saga.pointUsed(), saga.couponUsed(), saga.failureReason(),
                saga.stepResends(), saga.cancelRequested(), saga.afterCompletion(), saga.currentCancel(),
                saga.paymentKey(), saga.history(), saga.createdAt(), saga.updatedAt());

        assertThat(restored.awaitingPaymentEndedAt()).contains(T0.plusSeconds(2));
        assertThat(restored.onTimeout(restored.updatedAt().plus(STEP), POLICY))
                .isEqualTo(new SagaAction.Pay(Money.of(7_000L), "pk-1"));
        assertThat(restored.submitPayment("pk-1", Money.of(7_000L), T0.plusSeconds(3)))
                .isEqualTo(new SagaAction.Ignore());
    }

    @Test
    void awaitingTimeout_beforeDeadline_doesNothing_evenAfterManyStepTimeouts() {
        OrderSaga saga = awaiting();
        Instant start = saga.updatedAt();
        int historySize = saga.history().size();

        assertThat(saga.onTimeout(start.plus(STEP), POLICY)).isEqualTo(new SagaAction.Ignore());
        assertThat(saga.onTimeout(start.plus(WAIT).minusMillis(1), POLICY)).isEqualTo(new SagaAction.Ignore());

        assertThat(saga.state()).isEqualTo(SagaState.AWAITING_PAYMENT);
        assertThat(saga.stepResends()).isZero();
        assertThat(saga.history()).hasSize(historySize);
        assertThat(saga.updatedAt()).isEqualTo(start);
    }

    @Test
    void awaitingTimeout_withPoints_refundsPointFirst_withoutPaymentCancel() {
        OrderSaga saga = awaiting();
        Instant deadline = saga.updatedAt().plus(WAIT);

        assertThat(saga.onTimeout(deadline, POLICY)).isEqualTo(new SagaAction.RefundPoint());

        assertThat(saga.state()).isEqualTo(SagaState.REFUNDING_POINT);
        String reason = "timeout: no payment in AWAITING_PAYMENT for 600s";
        assertThat(saga.failureReason()).isEqualTo(reason);
        assertThat(saga.history().getLast())
                .isEqualTo(new SagaHistoryEntry(OrderSaga.PAYMENT_WAIT_EXPIRED, SagaState.REFUNDING_POINT, reason,
                        deadline));
        assertThat(saga.history()).extracting(SagaHistoryEntry::event).doesNotContain(OrderSaga.TIMEOUT_GIVE_UP);
        assertThat(saga.updatedAt()).isEqualTo(deadline);
        assertThat(saga.awaitingPaymentEndedAt()).contains(deadline);

        assertThat(saga.handle(POINT_REFUNDED, null, deadline)).isEqualTo(new SagaAction.ReleaseStock());
        assertThat(saga.handle(STOCK_RELEASED, null, deadline)).isEqualTo(new SagaAction.Cancel(reason, false));
        assertThat(saga.history()).extracting(SagaHistoryEntry::state).doesNotContain(SagaState.CANCELLING_PAYMENT);
    }

    @Test
    void awaitingTimeout_withCouponOnly_restoresCouponFirst() {
        OrderSaga saga = startWithCoupon(0L);
        saga.handle(STOCK_RESERVED, null, T0);
        saga.handle(COUPON_USED, null, T0);
        assertThat(saga.state()).isEqualTo(SagaState.AWAITING_PAYMENT);

        assertThat(saga.onTimeout(T0.plus(WAIT), POLICY)).isEqualTo(new SagaAction.RestoreCoupon());
        assertThat(saga.state()).isEqualTo(SagaState.RESTORING_COUPON);
        assertThat(saga.handle(COUPON_RESTORED, null, T0.plus(WAIT))).isEqualTo(new SagaAction.ReleaseStock());
    }

    @Test
    void awaitingTimeout_withPointsAndCoupon_refundsPointThenRestoresCoupon() {
        OrderSaga saga = startWithCoupon(1_000L);
        saga.handle(STOCK_RESERVED, null, T0);
        saga.handle(COUPON_USED, null, T0);
        saga.handle(POINT_USED, null, T0);

        assertThat(saga.onTimeout(T0.plus(WAIT), POLICY)).isEqualTo(new SagaAction.RefundPoint());
        assertThat(saga.handle(POINT_REFUNDED, null, T0.plus(WAIT))).isEqualTo(new SagaAction.RestoreCoupon());
    }

    @Test
    void awaitingTimeout_withoutPointsOrCoupon_releasesStock() {
        OrderSaga saga = start(0L);
        saga.handle(STOCK_RESERVED, null, T0);

        assertThat(saga.onTimeout(T0.plus(WAIT), POLICY)).isEqualTo(new SagaAction.ReleaseStock());
        assertThat(saga.state()).isEqualTo(SagaState.RELEASING_STOCK);
    }

    @Test
    void lateSubmit_afterExpiry_isConflict() {
        OrderSaga saga = awaiting();
        saga.onTimeout(saga.updatedAt().plus(WAIT), POLICY);

        assertThatThrownBy(() -> saga.submitPayment("pk-1", Money.of(7_000L), T0.plus(WAIT).plusSeconds(5)))
                .isInstanceOfSatisfying(PaymentConflictException.class,
                        e -> assertThat(e.code()).isEqualTo(PaymentConflictException.Code.NOT_AWAITING_PAYMENT));
        assertThat(saga.state()).isEqualTo(SagaState.REFUNDING_POINT);
        assertThat(saga.paymentKey()).isNull();
    }

    @Test
    void userCancelWhileAwaiting_compensatesImmediately_andLaterSubmitIsConflict() {
        OrderSaga saga = awaiting();
        Instant at = T0.plusSeconds(30);

        assertThat(saga.requestCancel(at)).isEqualTo(new SagaAction.RefundPoint());

        assertThat(saga.state()).isEqualTo(SagaState.REFUNDING_POINT);
        assertThat(saga.cancelRequested()).isTrue();
        assertThat(saga.afterCompletion()).isFalse();
        assertThat(saga.failureReason()).isEqualTo(OrderSaga.USER_CANCEL_REASON);
        assertThat(saga.history().getLast())
                .isEqualTo(new SagaHistoryEntry(OrderSaga.CANCEL_REQUESTED, SagaState.REFUNDING_POINT, null, at));
        assertThat(saga.awaitingPaymentEndedAt()).contains(at);

        assertThatThrownBy(() -> saga.submitPayment("pk-1", Money.of(7_000L), at.plusSeconds(1)))
                .isInstanceOfSatisfying(PaymentConflictException.class,
                        e -> assertThat(e.code()).isEqualTo(PaymentConflictException.Code.NOT_AWAITING_PAYMENT));

        // 다시 취소해도 아무것도 바꾸지 않는다
        assertThat(saga.requestCancel(at.plusSeconds(2))).isEqualTo(new SagaAction.Ignore());
        assertThat(saga.handle(POINT_REFUNDED, null, at.plusSeconds(3))).isEqualTo(new SagaAction.ReleaseStock());
        assertThat(saga.handle(STOCK_RELEASED, null, at.plusSeconds(4)))
                .isEqualTo(new SagaAction.Cancel(OrderSaga.USER_CANCEL_REASON, false));
    }

    @Test
    void userCancelWhileAwaiting_withoutPoints_releasesStock() {
        OrderSaga saga = start(0L);
        saga.handle(STOCK_RESERVED, null, T0);

        assertThat(saga.requestCancel(T0.plusSeconds(1))).isEqualTo(new SagaAction.ReleaseStock());
        assertThat(saga.state()).isEqualTo(SagaState.RELEASING_STOCK);
    }

    @Test
    void policy_threeArgConstructor_defaultsAwaitingPaymentToTenMinutes() {
        assertThat(new SagaTimeoutPolicy(STEP, 1, 1).awaitingPayment()).isEqualTo(Duration.ofMinutes(10));
        assertThatThrownBy(() -> new SagaTimeoutPolicy(STEP, 1, 1, Duration.ZERO))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
