package com.klmin.commerce.orderservice.order.domain;

import com.klmin.commerce.orderservice.common.error.DomainValidationException;
import org.assertj.core.api.ThrowableAssert;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;

import static com.klmin.commerce.orderservice.TestProductIds.pid;
import static com.klmin.commerce.orderservice.TestUserIds.uid;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** 완료된 주문의 줄 단위 취소 (ADR 0024): 현금 먼저 배분, 기한, 충돌, 같은 요청 */
class OrderPartialCancelTest {

    private static final Instant T0 = Instant.parse("2026-12-01T00:00:00Z");
    private static final Instant T1 = T0.plusSeconds(60);
    private static final Duration WINDOW = Duration.ofDays(7);

    /** 합계 2,800 (2,000 + 500 + 300), 포인트 1,000, 결제 1,800. T0 에 완료 */
    private static Order completed() {
        Order order = Order.place(UUID.randomUUID(), UserId.of(uid(1)), List.of(
                        OrderLine.of(pid(10), 2, 1_000L), OrderLine.of(pid(11), 1, 500L), OrderLine.of(pid(12), 1, 300L)),
                Points.of(1_000L), T0);
        order.complete(T0);
        return order;
    }

    private static Order.CancellationRequest cancel(Order order, Instant now, UUID... productIds) {
        return order.requestPartialCancel(UUID.randomUUID(), Arrays.stream(productIds).map(ProductId::of).toList(),
                null, now, WINDOW);
    }

    @Test
    void complete_recordsCompletedAt_andReturnableUntil() {
        Order order = completed();

        assertThat(order.completedAt()).isEqualTo(T0);
        assertThat(order.returnableUntil(WINDOW)).isEqualTo(T0.plus(WINDOW));
        Order pending = Order.place(UUID.randomUUID(), UserId.of(uid(1)), List.of(OrderLine.of(pid(10), 1, 1L)),
                Points.ZERO, T0);
        assertThat(pending.returnableUntil(WINDOW)).isNull();
    }

    // 현금 먼저: 결제 금액을 넘는 만큼만 포인트. 두 번에 나눠 모두 취소하면 합이 결제 금액·사용 포인트와 정확히 같다
    @Test
    void allocation_isCashFirst_andSumsExactlyToPaidAndPoint() {
        Order order = completed();

        Order.CancellationRequest first = cancel(order, T1, pid(11));
        assertThat(first.created()).isTrue();
        assertThat(first.cancelsRest()).isFalse();
        assertThat(first.cancellation().refundAmount()).isEqualTo(Money.of(500L));
        assertThat(first.cancellation().refundPoint()).isEqualTo(Points.ZERO);
        assertThat(order.lines()).extracting(OrderLine::isCancelled).containsExactly(false, true, false);
        assertThat(order.productIdsOf(first.cancellation().id())).containsExactly(ProductId.of(pid(11)));
        assertThat(order.completeCancellation(first.cancellation().id(), T1)).isTrue();
        assertThat(order.status()).isEqualTo(OrderStatus.COMPLETED);

        Order.CancellationRequest rest = cancel(order, T1, pid(10), pid(12));
        assertThat(rest.cancelsRest()).isTrue();
        // 남은 현금 1,300 을 먼저, 나머지 1,000 은 포인트
        assertThat(rest.cancellation().refundAmount()).isEqualTo(Money.of(1_300L));
        assertThat(rest.cancellation().refundPoint()).isEqualTo(Points.of(1_000L));
        assertThat(order.cancelRequestedAt()).isEqualTo(T1);
        assertThat(order.remainingLines()).isEmpty();

        assertThat(order.completeCancellation(rest.cancellation().id(), T1.plusSeconds(1))).isTrue();
        assertThat(order.status()).isEqualTo(OrderStatus.CANCELLED);
        assertThat(order.cancelReason()).isEqualTo(OrderSaga.USER_CANCEL_REASON);
        assertThat(order.cancellations().stream().mapToLong(c -> c.refundAmount().value()).sum())
                .isEqualTo(order.paidAmount().value());
        assertThat(order.cancellations().stream().mapToLong(c -> c.refundPoint().value()).sum())
                .isEqualTo(order.pointAmount().value());
        // 끝난 취소 건은 다시 끝나지 않는다
        assertThat(order.completeCancellation(rest.cancellation().id(), T1.plusSeconds(2))).isFalse();
    }

    @Test
    void cancellationLargerThanCash_takesRestFromPoint() {
        Order order = completed();

        Order.CancellationRequest request = cancel(order, T1, pid(10));

        assertThat(request.cancellation().refundAmount()).isEqualTo(Money.of(1_800L));
        assertThat(request.cancellation().refundPoint()).isEqualTo(Points.of(200L));
    }

    @Test
    void lastCancellation_reasonBecomesOrderCancelReason() {
        Order order = completed();
        Order.CancellationRequest all = order.requestPartialCancel(UUID.randomUUID(),
                List.of(ProductId.of(pid(10)), ProductId.of(pid(11)), ProductId.of(pid(12))), "  단순 변심  ", T1,
                WINDOW);

        order.completeCancellation(all.cancellation().id(), T1);

        assertThat(order.cancelReason()).isEqualTo("단순 변심");
    }

    @Test
    void sameProductsWhileInProgress_returnsSameCancellation_othersConflict() {
        Order order = completed();
        Order.CancellationRequest first = cancel(order, T1, pid(10), pid(11));

        Order.CancellationRequest again = cancel(order, T1, pid(11), pid(10));
        assertThat(again.created()).isFalse();
        assertThat(again.cancellation()).isEqualTo(first.cancellation());
        assertThat(order.cancellations()).hasSize(1);

        assertConflict(() -> cancel(order, T1, pid(12)), CancellationConflictException.Code.CANCELLATION_IN_PROGRESS);
        assertConflict(() -> cancel(order, T1, pid(10)), CancellationConflictException.Code.CANCELLATION_IN_PROGRESS);
    }

    @Test
    void alreadyCancelledLine_conflicts() {
        Order order = completed();
        Order.CancellationRequest first = cancel(order, T1, pid(10));
        order.completeCancellation(first.cancellation().id(), T1);

        assertConflict(() -> cancel(order, T1, pid(10), pid(11)), CancellationConflictException.Code.ALREADY_CANCELLED);
        assertThat(order.lines()).extracting(OrderLine::isCancelled).containsExactly(true, false, false);
    }

    @Test
    void returnWindow_expiredAfterSevenDays() {
        Order order = completed();

        assertConflict(() -> cancel(order, T0.plus(WINDOW).plusMillis(1), pid(10)),
                CancellationConflictException.Code.RETURN_WINDOW_EXPIRED);
        assertThat(cancel(order, T0.plus(WINDOW), pid(10)).created()).isTrue();
    }

    // 완료 시각이 없는 옛 데이터는 마지막 변경 시각부터 센다
    @Test
    void returnWindow_withoutCompletedAt_usesUpdatedAt() {
        Order order = Order.restore(UUID.randomUUID(), UserId.of(uid(1)), List.of(OrderLine.of(pid(10), 1, 100L)),
                Points.ZERO, OrderStatus.COMPLETED, null, T0.minusSeconds(10), T0);

        assertThat(order.returnableUntil(WINDOW)).isEqualTo(T0.plus(WINDOW));
    }

    @Test
    void notCompletedOrder_conflicts() {
        Order pending = Order.place(UUID.randomUUID(), UserId.of(uid(1)), List.of(OrderLine.of(pid(10), 1, 100L)),
                Points.ZERO, T0);
        assertConflict(() -> cancel(pending, T1, pid(10)), CancellationConflictException.Code.NOT_COMPLETED);
        pending.cancel("x", T1);
        assertConflict(() -> cancel(pending, T1, pid(10)), CancellationConflictException.Code.NOT_COMPLETED);
    }

    @Test
    void invalidProducts_areValidationErrors() {
        Order order = completed();

        assertThatThrownBy(() -> cancel(order, T1)).isInstanceOf(DomainValidationException.class);
        assertThatThrownBy(() -> order.requestPartialCancel(UUID.randomUUID(), null, null, T1, WINDOW))
                .isInstanceOf(DomainValidationException.class);
        assertThatThrownBy(() -> cancel(order, T1, pid(10), pid(10)))
                .isInstanceOf(DomainValidationException.class).hasMessageContaining("duplicate");
        assertThatThrownBy(() -> cancel(order, T1, pid(99)))
                .isInstanceOf(DomainValidationException.class).hasMessageContaining("not in order");
        assertThat(order.cancellations()).isEmpty();
        assertThat(order.lines()).noneMatch(OrderLine::isCancelled);
    }

    private static void assertConflict(ThrowableAssert.ThrowingCallable call, CancellationConflictException.Code code) {
        assertThatThrownBy(call).isInstanceOfSatisfying(CancellationConflictException.class,
                e -> assertThat(e.code()).isEqualTo(code));
    }
}
