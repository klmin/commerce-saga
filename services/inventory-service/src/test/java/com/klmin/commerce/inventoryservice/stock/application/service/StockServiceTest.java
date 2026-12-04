package com.klmin.commerce.inventoryservice.stock.application.service;

import com.klmin.commerce.inventoryservice.stock.application.StockLinesReturnRejectedException;
import com.klmin.commerce.inventoryservice.stock.application.StockReservationRaceException;
import com.klmin.commerce.inventoryservice.stock.application.port.in.ReturnStockLinesCommand;
import com.klmin.commerce.inventoryservice.stock.application.port.in.ReserveStockCommand;
import com.klmin.commerce.inventoryservice.stock.application.port.out.PublishStockEventPort;
import com.klmin.commerce.inventoryservice.stock.application.port.out.SendStockReplyPort;
import com.klmin.commerce.inventoryservice.stock.application.port.out.StockPort;
import com.klmin.commerce.inventoryservice.stock.application.port.out.StockReservationPort;
import com.klmin.commerce.inventoryservice.stock.domain.AvailabilityChange;
import com.klmin.commerce.inventoryservice.stock.domain.ProductId;
import com.klmin.commerce.inventoryservice.stock.domain.ReservationLine;
import com.klmin.commerce.inventoryservice.stock.domain.ReservationStatus;
import com.klmin.commerce.inventoryservice.stock.domain.Stock;
import com.klmin.commerce.inventoryservice.stock.domain.StockReservation;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class StockServiceTest {

    private static final Instant NOW = Instant.parse("2026-11-22T00:00:00Z");
    private static final UUID P1 = UUID.fromString("01900000-0000-7000-8000-0000000000a1");
    private static final UUID P2 = UUID.fromString("01900000-0000-7000-8000-0000000000a2");
    private static final UUID UNKNOWN = UUID.fromString("01900000-0000-7000-8000-0000000000ff");

    private final InMemoryStocks stocks = new InMemoryStocks();
    private final InMemoryReservations reservations = new InMemoryReservations();
    private final RecordingReplies replies = new RecordingReplies();
    private final InMemoryProcessedMessages processed = new InMemoryProcessedMessages();
    private final RecordingStockEvents events = new RecordingStockEvents();
    private final StockService service =
            new StockService(stocks, reservations, replies, processed, events, Clock.fixed(NOW, ZoneOffset.UTC));

    private static ReserveStockCommand command(UUID orderId, ReserveStockCommand.Line... lines) {
        return new ReserveStockCommand(orderId, List.of(lines));
    }

    private static ReserveStockCommand.Line line(UUID productId, int quantity) {
        return new ReserveStockCommand.Line(productId, quantity);
    }

    @Test
    void reserve_allLines_reservesAndRepliesReserved() {
        stocks.put(P1, 10);
        stocks.put(P2, 5);
        UUID orderId = UUID.randomUUID();

        service.reserve(UUID.randomUUID(), command(orderId, line(P1, 3), line(P2, 5)));

        assertThat(stocks.available(P1)).isEqualTo(7);
        assertThat(stocks.reserved(P1)).isEqualTo(3);
        assertThat(stocks.available(P2)).isZero();
        assertThat(reservations.store.get(orderId).status()).isEqualTo(ReservationStatus.RESERVED);
        assertThat(replies.log).containsExactly("reserved:" + orderId);
    }

    @Test
    void reserve_insufficientStock_reservesNothingAndRepliesFailed() {
        stocks.put(P1, 10);
        stocks.put(P2, 1);
        UUID orderId = UUID.randomUUID();

        service.reserve(UUID.randomUUID(), command(orderId, line(P1, 3), line(P2, 2)));

        // 앞 항목도 잡지 않는다 (전부 아니면 전무)
        assertThat(stocks.available(P1)).isEqualTo(10);
        assertThat(stocks.available(P2)).isEqualTo(1);
        assertThat(reservations.store.get(orderId).status()).isEqualTo(ReservationStatus.REJECTED);
        assertThat(replies.log).containsExactly("failed:" + orderId + ":insufficient stock: productId=" + P2);
    }

    @Test
    void reserve_insufficientStock_isRejectedWithoutLocking() {
        stocks.put(P1, 1);

        service.reserve(UUID.randomUUID(), command(UUID.randomUUID(), line(P1, 2)));

        assertThat(stocks.lockCalls).isZero();
    }

    // 확인 때는 있었는데 차감 때 다른 예약이 가져갔다: 예외로 트랜잭션을 롤백시켜 다시 받게 한다 (ADR 0023)
    @Test
    void reserve_stockTakenBetweenCheckAndUpdate_throwsToRollBackAndRetry() {
        stocks.put(P1, 1);
        UUID orderId = UUID.randomUUID();
        stocks.beforeReserve = () -> stocks.put(P1, 0);

        assertThatThrownBy(() -> service.reserve(UUID.randomUUID(), command(orderId, line(P1, 1))))
                .isInstanceOf(StockReservationRaceException.class);

        // 다시 받았을 때(새 트랜잭션)는 확인 단계에서 재고 부족으로 거절한다
        stocks.beforeReserve = () -> { };
        reservations.store.clear();
        replies.log.clear();
        service.reserve(UUID.randomUUID(), command(orderId, line(P1, 1)));
        assertThat(reservations.store.get(orderId).status()).isEqualTo(ReservationStatus.REJECTED);
        assertThat(replies.log).containsExactly("failed:" + orderId + ":insufficient stock: productId=" + P1);
    }

    @Test
    void reserve_unknownProduct_repliesFailed() {
        stocks.put(P1, 10);
        UUID orderId = UUID.randomUUID();

        service.reserve(UUID.randomUUID(), command(orderId, line(P1, 1), line(UNKNOWN, 1)));

        assertThat(stocks.available(P1)).isEqualTo(10);
        assertThat(replies.log).containsExactly("failed:" + orderId + ":unknown product: productId=" + UNKNOWN);
    }

    @Test
    void reserve_invalidCommand_repliesFailedWithoutTouchingStock() {
        stocks.put(P1, 10);
        UUID a = UUID.randomUUID();
        UUID b = UUID.randomUUID();
        UUID c = UUID.randomUUID();

        service.reserve(UUID.randomUUID(), command(a));
        service.reserve(UUID.randomUUID(), command(b, line(P1, 0)));
        service.reserve(UUID.randomUUID(), command(c, line(P1, 1), line(P1, 1)));
        service.reserve(UUID.randomUUID(), command(UUID.randomUUID(), line(null, 1)));

        assertThat(stocks.available(P1)).isEqualTo(10);
        assertThat(stocks.lockCalls).isZero();
        assertThat(replies.log).hasSize(4).allMatch(s -> s.startsWith("failed:") && s.contains("invalid command"));
    }

    @Test
    void duplicateCommand_doesNotReserveTwice_andRepliesSameResult() {
        stocks.put(P1, 10);
        UUID orderId = UUID.randomUUID();

        service.reserve(UUID.randomUUID(), command(orderId, line(P1, 3)));
        service.reserve(UUID.randomUUID(), command(orderId, line(P1, 3)));

        assertThat(stocks.available(P1)).isEqualTo(7);
        assertThat(stocks.reserved(P1)).isEqualTo(3);
        assertThat(replies.log).containsExactly("reserved:" + orderId, "reserved:" + orderId);
    }

    @Test
    void redeliveredMessage_isSkipped_withoutChangingStockOrReplying() {
        stocks.put(P1, 10);
        UUID orderId = UUID.randomUUID();
        UUID reserveId = UUID.randomUUID();
        UUID releaseId = UUID.randomUUID();

        service.reserve(reserveId, command(orderId, line(P1, 3)));
        service.reserve(reserveId, command(orderId, line(P1, 3)));
        service.release(releaseId, orderId);
        service.release(releaseId, orderId);
        service.reserve(reserveId, command(orderId, line(P1, 3)));   // 보상 뒤 늦게 다시 온 원래 메시지

        assertThat(stocks.available(P1)).isEqualTo(10);
        assertThat(stocks.reserved(P1)).isZero();
        assertThat(replies.log).containsExactly("reserved:" + orderId, "released:" + orderId);
        assertThat(processed.ids).containsExactlyInAnyOrder(reserveId, releaseId);
    }

    @Test
    void redeliveredOrderCompleted_confirmsOnce() {
        stocks.put(P1, 10);
        UUID orderId = UUID.randomUUID();
        UUID eventId = UUID.randomUUID();
        service.reserve(UUID.randomUUID(), command(orderId, line(P1, 3)));

        service.confirm(eventId, orderId);
        service.confirm(eventId, orderId);

        assertThat(stocks.available(P1)).isEqualTo(7);
        assertThat(stocks.reserved(P1)).isZero();
        assertThat(reservations.store.get(orderId).status()).isEqualTo(ReservationStatus.CONFIRMED);
    }

    @Test
    void duplicateCommand_afterRejection_repliesFailedAgain_evenIfStockRefilled() {
        stocks.put(P1, 1);
        UUID orderId = UUID.randomUUID();
        service.reserve(UUID.randomUUID(), command(orderId, line(P1, 2)));

        stocks.put(P1, 100);
        service.reserve(UUID.randomUUID(), command(orderId, line(P1, 2)));

        assertThat(stocks.available(P1)).isEqualTo(100);
        assertThat(replies.log).hasSize(2).allMatch(s -> s.startsWith("failed:"));
    }

    @Test
    void release_returnsReservedStock_andRepliesReleased() {
        stocks.put(P1, 10);
        stocks.put(P2, 5);
        UUID orderId = UUID.randomUUID();
        service.reserve(UUID.randomUUID(), command(orderId, line(P1, 3), line(P2, 2)));

        service.release(UUID.randomUUID(), orderId);

        assertThat(stocks.available(P1)).isEqualTo(10);
        assertThat(stocks.reserved(P1)).isZero();
        assertThat(stocks.available(P2)).isEqualTo(5);
        assertThat(reservations.store.get(orderId).status()).isEqualTo(ReservationStatus.RELEASED);
        assertThat(replies.log).containsExactly("reserved:" + orderId, "released:" + orderId);
    }

    @Test
    void duplicateRelease_returnsStockOnce_butRepliesEveryTime() {
        stocks.put(P1, 10);
        UUID orderId = UUID.randomUUID();
        service.reserve(UUID.randomUUID(), command(orderId, line(P1, 3)));

        service.release(UUID.randomUUID(), orderId);
        service.release(UUID.randomUUID(), orderId);

        assertThat(stocks.available(P1)).isEqualTo(10);
        assertThat(replies.log).containsExactly("reserved:" + orderId, "released:" + orderId, "released:" + orderId);
    }

    @Test
    void release_ofRejectedReservation_changesNothing_andRepliesReleased() {
        stocks.put(P1, 1);
        UUID orderId = UUID.randomUUID();
        service.reserve(UUID.randomUUID(), command(orderId, line(P1, 5)));

        service.release(UUID.randomUUID(), orderId);

        assertThat(stocks.available(P1)).isEqualTo(1);
        assertThat(reservations.store.get(orderId).status()).isEqualTo(ReservationStatus.REJECTED);
        assertThat(replies.log).last().isEqualTo("released:" + orderId);
    }

    @Test
    void release_withoutReservation_blocksLateReserve() {
        stocks.put(P1, 10);
        UUID orderId = UUID.randomUUID();

        service.release(UUID.randomUUID(), orderId);
        service.reserve(UUID.randomUUID(), command(orderId, line(P1, 3)));

        assertThat(stocks.available(P1)).isEqualTo(10);
        assertThat(replies.log).containsExactly("released:" + orderId,
                "failed:" + orderId + ":reservation already released");
    }

    @Test
    void confirm_movesReservedToSold_once() {
        stocks.put(P1, 10);
        UUID orderId = UUID.randomUUID();
        service.reserve(UUID.randomUUID(), command(orderId, line(P1, 3)));

        service.confirm(UUID.randomUUID(), orderId);
        service.confirm(UUID.randomUUID(), orderId);

        assertThat(stocks.available(P1)).isEqualTo(7);
        assertThat(stocks.reserved(P1)).isZero();
        assertThat(reservations.store.get(orderId).status()).isEqualTo(ReservationStatus.CONFIRMED);
        // 확정 후 재전송된 ReserveStock 에는 성공으로 응답 (재고는 그대로)
        service.reserve(UUID.randomUUID(), command(orderId, line(P1, 3)));
        assertThat(stocks.available(P1)).isEqualTo(7);
        assertThat(replies.log).last().isEqualTo("reserved:" + orderId);
    }

    // 커맨드 묶음(ADR 0027)과 같은 락 순서: 재고 행(상품 id 순)을 먼저, 예약 행을 나중에. 순서가 엇갈리면 묶음과 주문 완료가 교착한다
    @Test
    void stocksAreLockedBeforeReservation_onEveryPath() {
        reservations.lockTrace = stocks.lockTrace;
        stocks.put(P1, 10);
        stocks.put(P2, 10);
        UUID confirmed = UUID.randomUUID(), released = UUID.randomUUID(), returned = UUID.randomUUID();
        service.reserve(UUID.randomUUID(), command(confirmed, line(P2, 1), line(P1, 1)));
        service.reserve(UUID.randomUUID(), command(released, line(P1, 1)));
        service.reserve(UUID.randomUUID(), command(returned, line(P1, 1), line(P2, 1)));
        stocks.lockTrace.clear();

        service.confirm(UUID.randomUUID(), confirmed);
        service.release(UUID.randomUUID(), released);
        service.returnLines(UUID.randomUUID(), new ReturnStockLinesCommand(returned, UUID.randomUUID(), List.of(P2)));
        service.returnStock(UUID.randomUUID(), returned);

        assertThat(stocks.lockTrace).containsExactly("stocks", "reservation", "stocks", "reservation",
                "stocks", "reservation", "stocks", "reservation");
        assertThat(stocks.lockedInOrder).containsExactly(List.of(ProductId.of(P1), ProductId.of(P2)),
                List.of(ProductId.of(P1)), List.of(ProductId.of(P2)), List.of(ProductId.of(P1), ProductId.of(P2)));
    }

    @Test
    void confirmAndReleaseAreExclusive() {
        stocks.put(P1, 10);
        UUID confirmed = UUID.randomUUID();
        UUID released = UUID.randomUUID();
        service.reserve(UUID.randomUUID(), command(confirmed, line(P1, 2)));
        service.reserve(UUID.randomUUID(), command(released, line(P1, 3)));

        service.confirm(UUID.randomUUID(), confirmed);
        service.release(UUID.randomUUID(), confirmed);   // 완료된 주문에 늦은 보상: 재고 그대로
        service.release(UUID.randomUUID(), released);
        service.confirm(UUID.randomUUID(), released);    // 보상된 주문에 늦은 완료: 재고 그대로

        assertThat(stocks.available(P1)).isEqualTo(8);
        assertThat(stocks.reserved(P1)).isZero();
    }

    // 완료 후 취소 (ADR 0020)
    @Test
    void returnStock_afterConfirm_restocksSoldQuantity_once() {
        stocks.put(P1, 10);
        stocks.put(P2, 5);
        UUID orderId = UUID.randomUUID();
        service.reserve(UUID.randomUUID(), command(orderId, line(P1, 3), line(P2, 2)));
        service.confirm(UUID.randomUUID(), orderId);

        service.returnStock(UUID.randomUUID(), orderId);
        service.returnStock(UUID.randomUUID(), orderId);

        assertThat(stocks.available(P1)).isEqualTo(10);
        assertThat(stocks.reserved(P1)).isZero();
        assertThat(stocks.available(P2)).isEqualTo(5);
        assertThat(reservations.store.get(orderId).status()).isEqualTo(ReservationStatus.RETURNED);
        assertThat(replies.log).containsExactly("reserved:" + orderId, "returned:" + orderId, "returned:" + orderId);
    }

    // 완료된 주문의 부분 취소 (ADR 0024): 확정분 중 그 줄만 다시 들이고, 같은 취소 건이 다시 와도 한 번만
    @Test
    void returnLines_afterConfirm_restocksOnlyThatLine_once() {
        stocks.put(P1, 10);
        stocks.put(P2, 5);
        UUID orderId = UUID.randomUUID();
        UUID cancellationId = UUID.randomUUID();
        service.reserve(UUID.randomUUID(), command(orderId, line(P1, 3), line(P2, 2)));
        service.confirm(UUID.randomUUID(), orderId);

        ReturnStockLinesCommand partial = new ReturnStockLinesCommand(orderId, cancellationId, List.of(P1));
        service.returnLines(UUID.randomUUID(), partial);
        service.returnLines(UUID.randomUUID(), partial);

        assertThat(stocks.available(P1)).isEqualTo(10);
        assertThat(stocks.available(P2)).isEqualTo(3);
        assertThat(reservations.store.get(orderId).status()).isEqualTo(ReservationStatus.CONFIRMED);
        assertThat(replies.log).endsWith("linesReturned:" + orderId + ":" + cancellationId,
                "linesReturned:" + orderId + ":" + cancellationId);
    }

    // 나머지 줄을 다른 취소 건으로 돌려받으면 RETURNED, 그 뒤 통째 반환은 아무것도 하지 않는다
    @Test
    void returnLines_allLinesInTwoCancellations_becomesReturned_andWholeReturnIsNoop() {
        stocks.put(P1, 10);
        stocks.put(P2, 5);
        UUID orderId = UUID.randomUUID();
        service.reserve(UUID.randomUUID(), command(orderId, line(P1, 3), line(P2, 2)));
        service.confirm(UUID.randomUUID(), orderId);

        service.returnLines(UUID.randomUUID(), new ReturnStockLinesCommand(orderId, UUID.randomUUID(), List.of(P1)));
        service.returnLines(UUID.randomUUID(), new ReturnStockLinesCommand(orderId, UUID.randomUUID(), List.of(P2)));
        service.returnStock(UUID.randomUUID(), orderId);

        assertThat(stocks.available(P1)).isEqualTo(10);
        assertThat(stocks.available(P2)).isEqualTo(5);
        assertThat(reservations.store.get(orderId).status()).isEqualTo(ReservationStatus.RETURNED);
    }

    // 확정(OrderCompleted) 전에 부분 반환이 먼저 오면 그 줄의 예약을 풀고, 늦은 확정은 남은 줄만 확정한다
    @Test
    void returnLines_beforeConfirm_releasesThatLine_andLateConfirmConfirmsOnlyTheRest() {
        stocks.put(P1, 10);
        stocks.put(P2, 5);
        UUID orderId = UUID.randomUUID();
        service.reserve(UUID.randomUUID(), command(orderId, line(P1, 3), line(P2, 2)));

        service.returnLines(UUID.randomUUID(), new ReturnStockLinesCommand(orderId, UUID.randomUUID(), List.of(P1)));
        service.confirm(UUID.randomUUID(), orderId);

        assertThat(stocks.available(P1)).isEqualTo(10);
        assertThat(stocks.reserved(P1)).isZero();
        assertThat(stocks.available(P2)).isEqualTo(3);
        assertThat(stocks.reserved(P2)).isZero();
        assertThat(reservations.store.get(orderId).status()).isEqualTo(ReservationStatus.CONFIRMED);
    }

    // 통째 반환(ADR 0020 경로)은 이미 부분 반환한 줄을 다시 들이지 않는다
    @Test
    void wholeReturn_afterPartialReturn_restocksOnlyTheRemainingLine() {
        stocks.put(P1, 10);
        stocks.put(P2, 5);
        UUID orderId = UUID.randomUUID();
        service.reserve(UUID.randomUUID(), command(orderId, line(P1, 3), line(P2, 2)));
        service.confirm(UUID.randomUUID(), orderId);
        service.returnLines(UUID.randomUUID(), new ReturnStockLinesCommand(orderId, UUID.randomUUID(), List.of(P1)));

        service.returnStock(UUID.randomUUID(), orderId);

        assertThat(stocks.available(P1)).isEqualTo(10);
        assertThat(stocks.available(P2)).isEqualTo(5);
        assertThat(reservations.store.get(orderId).status()).isEqualTo(ReservationStatus.RETURNED);
    }

    @Test
    void returnLines_missingReservationOrUnknownProduct_isRejected_withoutChanges() {
        stocks.put(P1, 10);
        UUID orderId = UUID.randomUUID();
        service.reserve(UUID.randomUUID(), command(orderId, line(P1, 3)));
        service.confirm(UUID.randomUUID(), orderId);

        assertThatThrownBy(() -> service.returnLines(UUID.randomUUID(),
                new ReturnStockLinesCommand(UUID.randomUUID(), UUID.randomUUID(), List.of(P1))))
                .isInstanceOf(StockLinesReturnRejectedException.class);
        assertThatThrownBy(() -> service.returnLines(UUID.randomUUID(),
                new ReturnStockLinesCommand(orderId, UUID.randomUUID(), List.of(P2))))
                .isInstanceOf(StockLinesReturnRejectedException.class);
        assertThat(stocks.available(P1)).isEqualTo(7);
    }

    // 해제·거절된 예약은 되돌릴 재고가 없다. 그래도 응답한다
    @Test
    void returnLines_ofReleasedReservation_changesNothing_butReplies() {
        stocks.put(P1, 10);
        UUID orderId = UUID.randomUUID();
        UUID cancellationId = UUID.randomUUID();
        service.reserve(UUID.randomUUID(), command(orderId, line(P1, 3)));
        service.release(UUID.randomUUID(), orderId);

        service.returnLines(UUID.randomUUID(), new ReturnStockLinesCommand(orderId, cancellationId, List.of(P1)));

        assertThat(stocks.available(P1)).isEqualTo(10);
        assertThat(reservations.store.get(orderId).status()).isEqualTo(ReservationStatus.RELEASED);
        assertThat(replies.log).endsWith("linesReturned:" + orderId + ":" + cancellationId);
    }

    // OrderCompleted 보다 ReturnStock 이 먼저 처리되면 예약을 풀고, 뒤늦은 확정은 아무것도 하지 않는다
    @Test
    void returnStock_beforeConfirm_releasesReservation_andLateConfirmIsNoop() {
        stocks.put(P1, 10);
        UUID orderId = UUID.randomUUID();
        service.reserve(UUID.randomUUID(), command(orderId, line(P1, 3)));

        service.returnStock(UUID.randomUUID(), orderId);
        service.confirm(UUID.randomUUID(), orderId);

        assertThat(stocks.available(P1)).isEqualTo(10);
        assertThat(stocks.reserved(P1)).isZero();
        assertThat(reservations.store.get(orderId).status()).isEqualTo(ReservationStatus.RETURNED);
    }

    @Test
    void returnStock_ofReleasedRejectedOrMissing_changesNothing_butReplies() {
        stocks.put(P1, 10);
        UUID released = UUID.randomUUID();
        UUID rejected = UUID.randomUUID();
        UUID missing = UUID.randomUUID();
        service.reserve(UUID.randomUUID(), command(released, line(P1, 3)));
        service.release(UUID.randomUUID(), released);
        service.reserve(UUID.randomUUID(), command(rejected, line(P1, 50)));

        service.returnStock(UUID.randomUUID(), released);
        service.returnStock(UUID.randomUUID(), rejected);
        service.returnStock(UUID.randomUUID(), missing);

        assertThat(stocks.available(P1)).isEqualTo(10);
        assertThat(reservations.store.get(released).status()).isEqualTo(ReservationStatus.RELEASED);
        assertThat(reservations.store.get(rejected).status()).isEqualTo(ReservationStatus.REJECTED);
        assertThat(reservations.store).doesNotContainKey(missing);
        assertThat(replies.log).endsWith("returned:" + released, "returned:" + rejected, "returned:" + missing);
    }

    @Test
    void returnStock_sameMessageTwice_isProcessedOnce() {
        stocks.put(P1, 10);
        UUID orderId = UUID.randomUUID();
        service.reserve(UUID.randomUUID(), command(orderId, line(P1, 3)));
        service.confirm(UUID.randomUUID(), orderId);
        UUID messageId = UUID.randomUUID();

        service.returnStock(messageId, orderId);
        service.returnStock(messageId, orderId);

        assertThat(stocks.available(P1)).isEqualTo(10);
        assertThat(replies.log).filteredOn(s -> s.startsWith("returned:")).hasSize(1);
    }

    // 반환된 주문에 늦게 온 ReserveStock 은 재고를 잡지 않고 실패로 응답한다
    @Test
    void lateReserve_afterReturn_isFailure() {
        stocks.put(P1, 10);
        UUID orderId = UUID.randomUUID();
        service.reserve(UUID.randomUUID(), command(orderId, line(P1, 3)));
        service.confirm(UUID.randomUUID(), orderId);
        service.returnStock(UUID.randomUUID(), orderId);

        service.reserve(UUID.randomUUID(), command(orderId, line(P1, 3)));

        assertThat(stocks.available(P1)).isEqualTo(10);
        assertThat(replies.log).last().isEqualTo("failed:" + orderId + ":reservation already released");
    }

    @Test
    void confirm_withoutReservation_isIgnored() {
        service.confirm(UUID.randomUUID(), UUID.randomUUID());

        assertThat(replies.log).isEmpty();
    }

    // 재고 행이 없는 상품은 팔 수 있는 재고 0 (ADR 0025)
    @Test
    void getStock_missingRow_isZero() {
        stocks.put(P1, 10);

        assertThat(service.getStock(P1).available()).isEqualTo(10);
        assertThat(service.getStock(P2).available()).isZero();
        assertThat(service.getStock(P2).reserved()).isZero();
    }

    // 여러 상품: 요청 순서대로, 중복은 한 번, 행이 없으면 0. 0개·50개 초과는 400
    @Test
    void getStocks_inRequestOrder_missingIsZero_andLimited() {
        stocks.put(P1, 10);

        assertThat(service.getStocks(List.of(P2, P1, P2))).extracting(s -> s.productId().value(), Stock::available)
                .containsExactly(org.assertj.core.groups.Tuple.tuple(P2, 0L), org.assertj.core.groups.Tuple.tuple(P1, 10L));
        assertThatThrownBy(() -> service.getStocks(List.of()))
                .isInstanceOf(com.klmin.commerce.inventoryservice.common.error.DomainValidationException.class);
        List<UUID> tooMany = java.util.stream.Stream.generate(UUID::randomUUID).limit(51).toList();
        assertThatThrownBy(() -> service.getStocks(tooMany))
                .isInstanceOf(com.klmin.commerce.inventoryservice.common.error.DomainValidationException.class);
    }

    // 예약으로 가용이 0 이 된 상품만 품절로 알린다. 0 이 아닌 상품·두 번째 예약 실패는 알리지 않는다 (ADR 0025)
    @Test
    void reserve_toZero_publishesSoldOutOnce() {
        stocks.put(P1, 10);
        stocks.put(P2, 5);

        service.reserve(UUID.randomUUID(), command(UUID.randomUUID(), line(P1, 3), line(P2, 5)));
        service.reserve(UUID.randomUUID(), command(UUID.randomUUID(), line(P2, 1)));

        assertThat(events.log).containsExactly(new AvailabilityChange(ProductId.of(P2), false, 1));
    }

    @Test
    void reserve_notToZero_publishesNothing() {
        stocks.put(P1, 10);

        service.reserve(UUID.randomUUID(), command(UUID.randomUUID(), line(P1, 9)));

        assertThat(events.log).isEmpty();
    }

    // 해제로 0 에서 올라가면 다시 살 수 있음. version 은 전환마다 1씩 오른다
    @Test
    void release_fromZero_publishesInStock_withNextVersion() {
        stocks.put(P1, 3);
        UUID orderId = UUID.randomUUID();
        service.reserve(UUID.randomUUID(), command(orderId, line(P1, 3)));

        service.release(UUID.randomUUID(), orderId);

        assertThat(events.log).containsExactly(new AvailabilityChange(ProductId.of(P1), false, 1),
                new AvailabilityChange(ProductId.of(P1), true, 2));
        assertThat(stocks.store.get(ProductId.of(P1)).availabilityVersion()).isEqualTo(2);
    }

    // 판매 확정은 가용을 바꾸지 않는다. 반환(재입고)은 0 에서 올라가면 알린다
    @Test
    void confirm_publishesNothing_thenReturn_publishesInStock() {
        stocks.put(P1, 2);
        UUID orderId = UUID.randomUUID();
        service.reserve(UUID.randomUUID(), command(orderId, line(P1, 2)));
        service.confirm(UUID.randomUUID(), orderId);
        assertThat(events.log).containsExactly(new AvailabilityChange(ProductId.of(P1), false, 1));

        service.returnStock(UUID.randomUUID(), orderId);

        assertThat(events.log).containsExactly(new AvailabilityChange(ProductId.of(P1), false, 1),
                new AvailabilityChange(ProductId.of(P1), true, 2));
    }

    // 가용이 남아 있는 상품의 해제는 전환이 아니다
    @Test
    void release_notFromZero_publishesNothing() {
        stocks.put(P1, 5);
        UUID orderId = UUID.randomUUID();
        service.reserve(UUID.randomUUID(), command(orderId, line(P1, 2)));

        service.release(UUID.randomUUID(), orderId);

        assertThat(events.log).isEmpty();
    }

    // 한 번도 알리지 않았는데 가용이 있는 행만 version 1 "살 수 있음"으로 한 번 알린다. 품절 행은 알리지 않는다(받는 쪽 기본값)
    @Test
    void initialAnnouncement_onlyUnannouncedInStock_once() {
        stocks.put(P1, 5);
        stocks.put(P2, 0);
        var initial = new InitialAvailabilityService(stocks, events, Clock.fixed(NOW, ZoneOffset.UTC), 100);

        assertThat(initial.announceBatch()).isEqualTo(1);
        assertThat(initial.announceBatch()).isZero();

        assertThat(events.log).containsExactly(new AvailabilityChange(ProductId.of(P1), true, 1));
        // 알린 뒤의 전환은 version 2 부터
        service.reserve(UUID.randomUUID(), command(UUID.randomUUID(), line(P1, 5)));
        assertThat(events.log).last().isEqualTo(new AvailabilityChange(ProductId.of(P1), false, 2));
    }

    // 예약이 롤백되면(경쟁) 알림도 같은 트랜잭션이라 나가지 않는다: 서비스는 예외 전에 알리지 않는다
    @Test
    void reserve_race_publishesNothing() {
        stocks.put(P1, 1);
        stocks.beforeReserve = () -> stocks.put(P1, 0);

        assertThatThrownBy(() -> service.reserve(UUID.randomUUID(), command(UUID.randomUUID(), line(P1, 1))))
                .isInstanceOf(StockReservationRaceException.class);
        assertThat(events.log).isEmpty();
    }

    static class InMemoryStocks implements StockPort {

        final Map<ProductId, Stock> store = new TreeMap<>();
        int lockCalls;
        // 잠그지 않은 확인과 차감 사이에 끼어드는 다른 예약 (ADR 0023 의 경쟁)
        Runnable beforeReserve = () -> { };

        void put(UUID productId, int available) {
            store.put(ProductId.of(productId), Stock.restore(ProductId.of(productId), available, 0, NOW));
        }

        long available(UUID productId) {
            return store.get(ProductId.of(productId)).available();
        }

        long reserved(UUID productId) {
            return store.get(ProductId.of(productId)).reserved();
        }

        @Override
        public Optional<Stock> findById(ProductId productId) {
            return Optional.ofNullable(store.get(productId)).map(InMemoryStocks::copy);
        }

        @Override
        public List<Stock> findAll(Collection<ProductId> productIds) {
            return productIds.stream().filter(store::containsKey).map(id -> copy(store.get(id))).toList();
        }

        // 조건부 UPDATE 흉내: 상품 순서대로 가용이 충분할 때만 옮긴다. 모자라면 실패 (앞 상품 변경은 남는다 = 롤백은 트랜잭션 몫).
        // 0 이 되면 같은 UPDATE 에서 version 을 올리고 품절 전환을 돌려준다
        @Override
        public ReserveResult reserve(List<ReservationLine> lines, Instant now) {
            lockCalls++;
            beforeReserve.run();
            List<AvailabilityChange> soldOut = new ArrayList<>();
            for (ReservationLine line : lines.stream().sorted(Comparator.comparing(ReservationLine::productId)).toList()) {
                Stock stock = Optional.ofNullable(store.get(line.productId())).map(InMemoryStocks::copy).orElse(null);
                if (stock == null || !stock.canReserve(line.quantity())) {
                    return ReserveResult.failed();
                }
                stock.reserve(line.quantity(), now);
                stock.availabilityChange().ifPresent(soldOut::add);
                store.put(stock.productId(), copy(stock));
            }
            return new ReserveResult(true, soldOut);
        }

        @Override
        public List<Stock> findAllForUpdate(Collection<ProductId> productIds) {
            lockCalls++;
            return productIds.stream().sorted().filter(store::containsKey).map(id -> copy(store.get(id))).toList();
        }

        /** lockInOrder 로 잠근 상품 (부른 차례마다, 잠그는 순서대로) */
        final List<List<ProductId>> lockedInOrder = new ArrayList<>();
        /** 잠근 차례 (재고·예약 락 순서 검사용, 예약 쪽과 같은 목록을 넣어 쓴다) */
        List<String> lockTrace = new ArrayList<>();

        @Override
        public void lockInOrder(Collection<ProductId> productIds) {
            lockedInOrder.add(productIds.stream().sorted().filter(store::containsKey).toList());
            lockTrace.add("stocks");
        }

        @Override
        public void update(Collection<Stock> stocks) {
            stocks.forEach(s -> store.put(s.productId(), copy(s)));
        }

        @Override
        public List<ProductId> markInitiallyAnnounced(int limit) {
            List<ProductId> marked = store.values().stream()
                    .filter(s -> s.availabilityVersion() == 0 && s.available() > 0)
                    .map(Stock::productId).limit(limit).toList();
            marked.forEach(id -> {
                Stock s = store.get(id);
                store.put(id, Stock.restore(id, s.available(), s.reserved(), 1, s.updatedAt()));
            });
            return marked;
        }

        @Override
        public void createIfAbsent(ProductId productId, Instant now) {
            store.putIfAbsent(productId, Stock.restore(productId, 0, 0, now));
        }

        private static Stock copy(Stock s) {
            return Stock.restore(s.productId(), s.available(), s.reserved(), s.availabilityVersion(), s.updatedAt());
        }
    }

    static class RecordingStockEvents implements PublishStockEventPort {

        final List<AvailabilityChange> log = new ArrayList<>();

        @Override
        public void availabilityChanged(AvailabilityChange change, Instant occurredAt) {
            log.add(change);
        }
    }

    static class InMemoryReservations implements StockReservationPort {

        final Map<UUID, StockReservation> store = new HashMap<>();
        List<String> lockTrace = new ArrayList<>();

        // 저장소처럼 매번 새 객체를 돌려준다 (서비스가 update 없이 객체만 바꾸면 반영되지 않게)
        @Override
        public Optional<StockReservation> findByOrderId(UUID orderId) {
            return Optional.ofNullable(store.get(orderId)).map(InMemoryReservations::copy);
        }

        @Override
        public Optional<StockReservation> findByOrderIdForUpdate(UUID orderId) {
            lockTrace.add("reservation");
            return findByOrderId(orderId);
        }

        @Override
        public Set<ProductId> productIdsOf(Collection<UUID> orderIds) {
            return orderIds.stream().map(store::get).filter(Objects::nonNull)
                    .flatMap(r -> r.lines().stream().map(ReservationLine::productId)).collect(Collectors.toSet());
        }

        @Override
        public void insert(StockReservation reservation) {
            if (store.putIfAbsent(reservation.orderId(), copy(reservation)) != null) {
                throw new IllegalStateException("duplicate reservation");
            }
        }

        @Override
        public void update(StockReservation reservation) {
            if (!store.containsKey(reservation.orderId())) {
                throw new IllegalStateException("not found");
            }
            store.put(reservation.orderId(), copy(reservation));
        }

        private static StockReservation copy(StockReservation r) {
            return StockReservation.restore(r.orderId(), r.status(), r.reason(), r.lines(), r.createdAt(),
                    r.updatedAt());
        }
    }

    static class RecordingReplies implements SendStockReplyPort {

        final List<String> log = new ArrayList<>();

        @Override
        public void stockReserved(UUID orderId) {
            log.add("reserved:" + orderId);
        }

        @Override
        public void stockReservationFailed(UUID orderId, String reason) {
            log.add("failed:" + orderId + ":" + reason);
        }

        @Override
        public void stockReleased(UUID orderId) {
            log.add("released:" + orderId);
        }

        @Override
        public void stockReturned(UUID orderId) {
            log.add("returned:" + orderId);
        }

        @Override
        public void stockLinesReturned(UUID orderId, UUID cancellationId) {
            log.add("linesReturned:" + orderId + ":" + cancellationId);
        }
    }
}
