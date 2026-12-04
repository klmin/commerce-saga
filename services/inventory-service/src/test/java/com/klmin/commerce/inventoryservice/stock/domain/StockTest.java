package com.klmin.commerce.inventoryservice.stock.domain;

import com.klmin.commerce.inventoryservice.common.error.ConflictException;
import com.klmin.commerce.inventoryservice.common.error.InvariantViolationException;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class StockTest {

    private static final Instant T0 = Instant.parse("2026-11-22T00:00:00Z");
    private static final ProductId P1 = ProductId.of(UUID.fromString("01900000-0000-7000-8000-0000000000a1"));

    @Test
    void reserve_movesAvailableToReserved() {
        Stock stock = Stock.restore(P1, 10, 0, T0);

        stock.reserve(Quantity.of(3), T0.plusSeconds(1));

        assertThat(stock.available()).isEqualTo(7);
        assertThat(stock.reserved()).isEqualTo(3);
        assertThat(stock.updatedAt()).isEqualTo(T0.plusSeconds(1));
    }

    @Test
    void canReserve_upToAvailable() {
        Stock stock = Stock.restore(P1, 2, 0, T0);

        assertThat(stock.canReserve(Quantity.of(2))).isTrue();
        assertThat(stock.canReserve(Quantity.of(3))).isFalse();
    }

    @Test
    void release_and_confirm() {
        Stock stock = Stock.restore(P1, 7, 3, T0);

        stock.release(Quantity.of(1), T0);
        assertThat(stock.available()).isEqualTo(8);
        assertThat(stock.reserved()).isEqualTo(2);

        stock.confirm(Quantity.of(2), T0);
        assertThat(stock.available()).isEqualTo(8);
        assertThat(stock.reserved()).isZero();
    }

    @Test
    void release_or_confirm_moreThanReserved_isInvariantViolation() {
        Stock stock = Stock.restore(P1, 7, 1, T0);

        assertThatThrownBy(() -> stock.release(Quantity.of(2), T0)).isInstanceOf(InvariantViolationException.class);
        assertThatThrownBy(() -> stock.confirm(Quantity.of(2), T0)).isInstanceOf(InvariantViolationException.class);
        assertThat(stock.reserved()).isEqualTo(1);
    }

    @Test
    void reserve_moreThanAvailable_fails_andKeepsStock() {
        Stock stock = Stock.restore(P1, 2, 0, T0);

        assertThatThrownBy(() -> stock.reserve(Quantity.of(3), T0)).isInstanceOf(IllegalStateException.class);
        assertThat(stock.available()).isEqualTo(2);
        assertThat(stock.reserved()).isZero();
    }

    @Test
    void adjust_addsToAvailable_andKeepsReserved() {
        Stock stock = Stock.restore(P1, 5, 2, T0);

        stock.adjust(10, T0.plusSeconds(1));
        assertThat(stock.available()).isEqualTo(15);
        assertThat(stock.reserved()).isEqualTo(2);
        assertThat(stock.updatedAt()).isEqualTo(T0.plusSeconds(1));

        stock.adjust(-15, T0.plusSeconds(2));
        assertThat(stock.available()).isZero();
        assertThat(stock.reserved()).isEqualTo(2);
    }

    @Test
    void adjust_belowZero_isConflict_andKeepsStock() {
        Stock stock = Stock.restore(P1, 3, 4, T0);

        // 예약 중인 수량(reserved)은 뺄 수 없다: 가용 3 만 차감할 수 있다
        assertThatThrownBy(() -> stock.adjust(-4, T0)).isInstanceOf(ConflictException.class)
                .hasMessageContaining("3");
        assertThat(stock.available()).isEqualTo(3);
        assertThat(stock.updatedAt()).isEqualTo(T0);
    }

    @Test
    void adjust_zeroOrOverTotal_isRejected() {
        Stock stock = Stock.restore(P1, Stock.MAX_TOTAL - 2, 0, T0);

        assertThatThrownBy(() -> stock.adjust(0, T0)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> stock.adjust(3, T0)).isInstanceOf(ConflictException.class);
        stock.adjust(2, T0);
        assertThat(stock.available()).isEqualTo(Stock.MAX_TOTAL);
    }

    // 예약분은 보상 때 가용으로 돌아온다. 입고가 그 합계를 넘기면 release 가 overflow 로 끝없이 재시도된다
    @Test
    void adjust_countsReservedInTotal_soReleaseNeverOverflows() {
        Stock stock = Stock.restore(P1, Stock.MAX_TOTAL - 2, 1, T0);

        assertThatThrownBy(() -> stock.adjust(2, T0)).isInstanceOf(ConflictException.class);
        stock.adjust(1, T0);
        stock.release(Quantity.of(1), T0);
        assertThat(stock.available()).isEqualTo(Stock.MAX_TOTAL);
        assertThat(stock.reserved()).isZero();
    }

    @Test
    void restock_addsToAvailable_withoutTouchingReserved() {
        Stock stock = Stock.restore(P1, 5, 2, T0);

        stock.restock(Quantity.of(3), T0.plusSeconds(1));

        assertThat(stock.available()).isEqualTo(8);
        assertThat(stock.reserved()).isEqualTo(2);
        assertThat(stock.updatedAt()).isEqualTo(T0.plusSeconds(1));
    }

    // 반환은 판매 확정분(입고 상한에 세지 않음)이 쌓여 들어온다. 옛 int 범위를 넘어도 보상이 실패하지 않는다 (V7 bigint)
    // 반환으로 상한을 넘은 재고도 관리자가 줄일 수 있다 (늘리는 조정만 상한을 본다)
    @Test
    void adjust_overTotalAfterReturns_allowsDecreaseOnly() {
        Stock stock = Stock.restore(P1, Stock.MAX_TOTAL + 2_000_000L, 0, T0);

        assertThatThrownBy(() -> stock.adjust(1, T0)).isInstanceOf(ConflictException.class);
        stock.adjust(-1_000_000, T0);

        assertThat(stock.available()).isEqualTo(Stock.MAX_TOTAL + 1_000_000L);
    }

    @Test
    void restock_beyondIntRange_doesNotOverflow() {
        Stock stock = Stock.restore(P1, Integer.MAX_VALUE - 1L, 0, T0);

        stock.restock(Quantity.of(1_000), T0);

        assertThat(stock.available()).isEqualTo(Integer.MAX_VALUE - 1L + 1_000);
    }

    @Test
    void quantityMustBePositive_andProductIdNotNull() {
        assertThatThrownBy(() -> Quantity.of(0)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> ProductId.of(null)).isInstanceOf(NullPointerException.class);
    }

    // "살 수 있음 ↔ 품절" 전환 (ADR 0025)
    @Test
    void reserveToZero_isSoldOutTransition_withNextVersion() {
        Stock stock = Stock.restore(P1, 2, 0, 4, T0);

        stock.reserve(Quantity.of(2), T0);

        assertThat(stock.availabilityChange()).contains(new AvailabilityChange(P1, false, 5));
        assertThat(stock.availabilityVersion()).isEqualTo(5);
    }

    @Test
    void releaseFromZero_isInStockTransition() {
        Stock stock = Stock.restore(P1, 0, 3, 1, T0);

        stock.release(Quantity.of(1), T0);

        assertThat(stock.availabilityChange()).contains(new AvailabilityChange(P1, true, 2));
    }

    @Test
    void changeWithinSameSide_isNotATransition() {
        Stock stock = Stock.restore(P1, 5, 0, 3, T0);

        stock.reserve(Quantity.of(4), T0);
        stock.confirm(Quantity.of(4), T0);

        assertThat(stock.availabilityChange()).isEmpty();
        assertThat(stock.availabilityVersion()).isEqualTo(3);
    }

    // 한 번 불러온 뒤 0 이 됐다가 다시 올라가면 불러올 때와 같은 쪽이라 전환이 아니다
    @Test
    void downAndBackUp_isNotATransition() {
        Stock stock = Stock.restore(P1, 2, 0, 1, T0);

        stock.adjust(-2, T0);
        stock.adjust(3, T0);

        assertThat(stock.availabilityChange()).isEmpty();
        assertThat(stock.availabilityVersion()).isEqualTo(1);
    }

    @Test
    void none_isZeroStock() {
        Stock stock = Stock.none(P1, T0);

        assertThat(stock.available()).isZero();
        assertThat(stock.reserved()).isZero();
        assertThat(stock.inStock()).isFalse();
        assertThat(stock.availabilityChange()).isEmpty();
    }
}
