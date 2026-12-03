package com.klmin.commerce.inventoryservice.stock.application.service;

import com.klmin.commerce.inventoryservice.stock.application.port.in.ProcessCommandBatchUseCase.Locks;
import com.klmin.commerce.inventoryservice.stock.domain.ProductId;
import com.klmin.commerce.inventoryservice.stock.domain.Quantity;
import com.klmin.commerce.inventoryservice.stock.domain.ReservationLine;
import com.klmin.commerce.inventoryservice.stock.domain.StockReservation;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 커맨드 묶음 (ADR 0027): 커맨드를 돌리기 전에 묶음이 건드릴 재고 행을 productId 순서로 한 번에 잠근다
 * (본문의 상품 + 주문만 온 커맨드의 예약 줄 상품). 여러 인스턴스의 묶음끼리 교착하지 않게
 */
class CommandBatchServiceTest {

    private static final Instant NOW = Instant.parse("2026-12-03T00:00:00Z");
    private static final UUID P1 = UUID.fromString("01900000-0000-7000-8000-000000000001");
    private static final UUID P2 = UUID.fromString("01900000-0000-7000-8000-000000000002");
    private static final UUID P3 = UUID.fromString("01900000-0000-7000-8000-000000000003");

    private final StockServiceTest.InMemoryStocks stocks = new StockServiceTest.InMemoryStocks();
    private final StockServiceTest.InMemoryReservations reservations = new StockServiceTest.InMemoryReservations();
    private final List<String> calls = new ArrayList<>();
    private final CommandBatchService service = new CommandBatchService(stocks, reservations,
            () -> calls.add("flush"));

    @Test
    void locksAllStocksInProductIdOrder_beforeCommands() {
        stocks.put(P1, 10);
        stocks.put(P2, 10);
        stocks.put(P3, 10);
        UUID releasedOrder = UUID.randomUUID();
        reservations.insert(StockReservation.reserved(releasedOrder,
                List.of(new ReservationLine(ProductId.of(P1), Quantity.of(1), null)), NOW));

        service.processInOneTransaction(new Locks(Set.of(P3, P2), Set.of(releasedOrder, UUID.randomUUID())),
                List.of(() -> calls.add("cmd1:" + stocks.lockedInOrder.size()), () -> calls.add("cmd2")));

        assertThat(stocks.lockedInOrder).containsExactly(List.of(ProductId.of(P1), ProductId.of(P2), ProductId.of(P3)));
        // 잠금이 첫 커맨드보다 먼저
        assertThat(calls).containsExactly("cmd1:1", "flush", "cmd2", "flush");
    }
}
