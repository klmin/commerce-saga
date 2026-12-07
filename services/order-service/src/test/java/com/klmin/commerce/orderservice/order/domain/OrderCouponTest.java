package com.klmin.commerce.orderservice.order.domain;

import com.klmin.commerce.orderservice.common.error.DomainValidationException;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static com.klmin.commerce.orderservice.TestProductIds.pid;
import static com.klmin.commerce.orderservice.TestUserIds.uid;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** 쿠폰 할인 배분과 결제·부분 취소 금액 (ADR 0028) */
class OrderCouponTest {

    private static final Instant T0 = Instant.parse("2026-12-07T00:00:00Z");
    private static final Duration WINDOW = Duration.ofDays(7);
    private static final UUID COUPON = UUID.fromString("01900000-0000-7000-8009-000000000001");

    private static Order place(List<OrderLine> lines, long point, UUID coupon, long discount) {
        return Order.place(UUID.randomUUID(), UserId.of(uid(1)), lines, Points.of(point), coupon, Money.of(discount),
                T0);
    }

    private static List<Long> shares(Order order) {
        return order.lines().stream().map(l -> l.discountShare().value()).toList();
    }

    @Test
    void discount_isSplitByLineAmount_andPaidAmountSubtractsIt() {
        // 6,000 / 4,000 에 할인 3,000 → 1,800 / 1,200 (나누어떨어짐)
        Order order = place(List.of(OrderLine.of(pid(1), 2, 3_000L), OrderLine.of(pid(2), 1, 4_000L)), 1_000L,
                COUPON, 3_000L);

        assertThat(shares(order)).containsExactly(1_800L, 1_200L);
        assertThat(order.totalAmount()).isEqualTo(Money.of(10_000L));
        assertThat(order.couponDiscount()).isEqualTo(Money.of(3_000L));
        assertThat(order.userCouponId()).isEqualTo(COUPON);
        assertThat(order.paidAmount()).isEqualTo(Money.of(6_000L));
    }

    @Test
    void leftoverWon_goesToLargestRemainderFirst_tieToEarlierLine() {
        // 1,000 x 3 줄에 할인 1,000 → 333.33 씩: 내림 333 x 3 = 999, 남는 1원은 나머지가 같으니 앞 줄
        Order even = place(List.of(OrderLine.of(pid(1), 1, 1_000L), OrderLine.of(pid(2), 1, 1_000L),
                OrderLine.of(pid(3), 1, 1_000L)), 0L, COUPON, 1_000L);
        assertThat(shares(even)).containsExactly(334L, 333L, 333L);

        // 100 / 200 / 700 에 할인 15 → 1.5 / 3 / 10.5: 내림 1 / 3 / 10 = 14, 나머지 0.5 가 같은 첫째·셋째 중 앞 줄
        Order uneven = place(List.of(OrderLine.of(pid(1), 1, 100L), OrderLine.of(pid(2), 1, 200L),
                OrderLine.of(pid(3), 1, 700L)), 0L, COUPON, 15L);
        assertThat(shares(uneven)).containsExactly(2L, 3L, 10L);

        // 1 / 1 / 98 에 할인 99 → 0.99 / 0.99 / 97.02: 내림 0 / 0 / 97 = 97, 남는 2원은 나머지가 큰 앞 두 줄
        Order skewed = place(List.of(OrderLine.of(pid(1), 1, 1L), OrderLine.of(pid(2), 1, 1L),
                OrderLine.of(pid(3), 1, 98L)), 0L, COUPON, 99L);
        assertThat(shares(skewed)).containsExactly(1L, 1L, 97L);
    }

    @Test
    void shares_sumToDiscount_andNeverExceedLineAmount() {
        List<OrderLine> lines = List.of(OrderLine.of(pid(1), 3, 333L), OrderLine.of(pid(2), 7, 1_001L),
                OrderLine.of(pid(3), 1, 1L), OrderLine.of(pid(4), 2, 49_999L));
        long total = lines.stream().mapToLong(l -> l.amount().value()).sum();
        for (long discount = 1; discount <= total; discount += 997) {
            Order order = place(lines, 0L, COUPON, discount);
            assertThat(shares(order).stream().mapToLong(Long::longValue).sum()).isEqualTo(discount);
            order.lines().forEach(l -> assertThat(l.discountShare().isGreaterThan(l.amount())).isFalse());
        }
        // 할인 = 총액이면 줄마다 줄 금액 그대로
        Order full = place(lines, 0L, COUPON, total);
        assertThat(full.lines()).allMatch(l -> l.discountShare().equals(l.amount()));
        assertThat(full.paidAmount()).isEqualTo(Money.ZERO);
    }

    @Test
    void largeAmounts_doNotOverflow() {
        // 줄 금액 최대(1,000 x 1억) 에 큰 할인: 할인 x 줄 금액이 long 을 넘어도 맞게 나눈다
        Order order = place(List.of(OrderLine.of(pid(1), 1_000, 100_000_000L), OrderLine.of(pid(2), 1, 1L)), 0L,
                COUPON, 99_999_999_999L);
        assertThat(shares(order).stream().mapToLong(Long::longValue).sum()).isEqualTo(99_999_999_999L);
    }

    @Test
    void invalidCouponInputs_are400() {
        List<OrderLine> lines = List.of(OrderLine.of(pid(1), 1, 10_000L));
        // 쿠폰 id 와 할인은 함께
        assertThatThrownBy(() -> place(lines, 0L, COUPON, 0L)).isInstanceOf(DomainValidationException.class);
        assertThatThrownBy(() -> place(lines, 0L, null, 1_000L)).isInstanceOf(DomainValidationException.class);
        // 할인이 총액보다 큼, 포인트 + 할인이 총액보다 큼
        assertThatThrownBy(() -> place(lines, 0L, COUPON, 10_001L)).isInstanceOf(DomainValidationException.class);
        assertThatThrownBy(() -> place(lines, 7_001L, COUPON, 3_000L)).isInstanceOf(DomainValidationException.class);
        // 포인트 + 할인 = 총액은 된다 (결제 0)
        assertThat(place(lines, 7_000L, COUPON, 3_000L).paidAmount()).isEqualTo(Money.ZERO);
    }

    @Test
    void restore_rejectsSharesThatDoNotSumToDiscount() {
        List<OrderLine> lines = List.of(OrderLine.of(pid(1), 1, 10_000L, 2_999L, null));
        assertThatThrownBy(() -> Order.restore(UUID.randomUUID(), UserId.of(uid(1)), lines, Points.ZERO, COUPON,
                Money.of(3_000L), OrderStatus.PENDING, null, null, null, List.of(), T0, T0))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void partialCancel_refundsLineAmountMinusShare_cashFirst_andFullCancelMatchesPaidPlusPoint() {
        // 6,000 / 4,000, 할인 3,000 (몫 1,800 / 1,200), 포인트 1,000, 결제 6,000
        Order order = place(List.of(OrderLine.of(pid(1), 2, 3_000L), OrderLine.of(pid(2), 1, 4_000L)), 1_000L,
                COUPON, 3_000L);
        order.complete(T0);

        Order.CancellationRequest first = order.requestPartialCancel(UUID.randomUUID(), List.of(ProductId.of(pid(1))),
                null, T0, WINDOW);
        // 6,000 - 1,800 = 4,200 을 현금으로
        assertThat(first.cancellation().refundAmount()).isEqualTo(Money.of(4_200L));
        assertThat(first.cancellation().refundPoint()).isEqualTo(Points.ZERO);
        assertThat(first.cancelsRest()).isFalse();
        order.completeCancellation(first.cancellation().id(), T0);

        Order.CancellationRequest rest = order.requestPartialCancel(UUID.randomUUID(), List.of(ProductId.of(pid(2))),
                null, T0, WINDOW);
        // 4,000 - 1,200 = 2,800: 남은 현금 1,800 + 포인트 1,000
        assertThat(rest.cancellation().refundAmount()).isEqualTo(Money.of(1_800L));
        assertThat(rest.cancellation().refundPoint()).isEqualTo(Points.of(1_000L));
        assertThat(rest.cancelsRest()).isTrue();
    }
}
