package com.klmin.commerce.inventoryservice.stock.adapter.in.messaging;

import com.klmin.commerce.contract.MessageHeaders;
import com.klmin.commerce.contract.Topics;
import com.klmin.commerce.contract.inventory.ReleaseStock;
import com.klmin.commerce.inventoryservice.common.error.NonRetryableMessageException;
import com.klmin.commerce.inventoryservice.stock.application.port.in.ProcessCommandBatchUseCase;
import com.klmin.commerce.inventoryservice.stock.application.port.in.ReleaseStockUseCase;
import com.klmin.commerce.inventoryservice.stock.application.port.in.ReserveStockUseCase;
import com.klmin.commerce.inventoryservice.stock.application.port.in.ReturnStockLinesUseCase;
import com.klmin.commerce.inventoryservice.stock.application.port.in.ReturnStockUseCase;
import io.micrometer.observation.ObservationRegistry;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.common.header.internals.RecordHeader;
import org.junit.jupiter.api.Test;
import org.springframework.kafka.listener.BatchListenerFailedException;
import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 재고 커맨드 묶음 (ADR 0027): 묶음이면 한 트랜잭션(유스케이스)으로, 예외면 한 건씩 다시, 한 건씩에서 실패한 레코드는 위치를 알린다
 */
class InventoryCommandBatchListenerTest {

    private final List<UUID> released = new ArrayList<>();
    private UUID failOn;
    private final ReleaseStockUseCase release = (messageId, orderId) -> {
        if (orderId.equals(failOn)) {
            throw new IllegalStateException("db down");
        }
        released.add(orderId);
    };
    private final InventoryCommandListener handler = new InventoryCommandListener(
            (ReserveStockUseCase) (id, c) -> { }, release, (ReturnStockUseCase) (id, o) -> { },
            (ReturnStockLinesUseCase) (id, c) -> { }, new JsonMapper());

    /** 묶음 트랜잭션 흉내: 차례로 부르고, 예외면 그 묶음에서 한 일을 되돌린다 */
    private final List<Integer> batches = new ArrayList<>();
    private final ProcessCommandBatchUseCase batchUseCase = commands -> {
        batches.add(commands.size());
        int before = released.size();
        try {
            commands.forEach(Runnable::run);
        } catch (RuntimeException e) {
            released.subList(before, released.size()).clear();
            throw e;
        }
    };
    private final InventoryCommandBatchListener listener = new InventoryCommandBatchListener(handler, batchUseCase,
            ObservationRegistry.NOOP, "inventory-service");

    private static ConsumerRecord<String, String> release(UUID orderId, long offset) {
        ConsumerRecord<String, String> r = new ConsumerRecord<>(Topics.INVENTORY_COMMAND, 0, offset,
                orderId.toString(), "{\"orderId\":\"" + orderId + "\"}");
        r.headers().add(new RecordHeader(MessageHeaders.ID, UUID.randomUUID().toString().getBytes(StandardCharsets.UTF_8)));
        r.headers().add(new RecordHeader(MessageHeaders.TYPE, ReleaseStock.TYPE.getBytes(StandardCharsets.UTF_8)));
        return r;
    }

    @Test
    void batch_isProcessedInOneTransaction_inOrder() {
        UUID a = UUID.randomUUID(), b = UUID.randomUUID(), c = UUID.randomUUID();

        listener.onMessages(List.of(release(a, 0), release(b, 1), release(c, 2)));

        assertThat(batches).containsExactly(3);
        assertThat(released).containsExactly(a, b, c);
    }

    // 한 건이면 묶음 트랜잭션 없이 지금처럼 처리한다
    @Test
    void singleRecord_skipsBatchTransaction() {
        UUID a = UUID.randomUUID();

        listener.onMessages(List.of(release(a, 0)));

        assertThat(batches).isEmpty();
        assertThat(released).containsExactly(a);
    }

    // 묶음 안 예외 → 묶음 되돌림 → 한 건씩 다시: 앞 레코드는 처리되고, 실패한 레코드의 위치를 알린다(오류 처리기가 그 레코드부터)
    @Test
    void failureInBatch_rollsBack_thenOneByOne_reportsFailedIndex() {
        UUID a = UUID.randomUUID(), b = UUID.randomUUID(), c = UUID.randomUUID();
        failOn = b;

        assertThatThrownBy(() -> listener.onMessages(List.of(release(a, 0), release(b, 1), release(c, 2))))
                .isInstanceOfSatisfying(BatchListenerFailedException.class, e -> {
                    assertThat(e.getIndex()).isEqualTo(1);
                    assertThat(e.getCause()).hasMessage("db down");
                });
        assertThat(batches).containsExactly(3);
        assertThat(released).containsExactly(a);
    }

    // 계약에 맞지 않는 메시지(영구 오류)도 같은 경로: 위치를 알리고, 원인은 NonRetryableMessageException 이라 그 레코드만 DLT
    @Test
    void poisonRecord_isReportedWithNonRetryableCause() {
        UUID a = UUID.randomUUID();
        ConsumerRecord<String, String> poison = new ConsumerRecord<>(Topics.INVENTORY_COMMAND, 0, 1, "k", "{}");

        assertThatThrownBy(() -> listener.onMessages(List.of(release(a, 0), poison)))
                .isInstanceOfSatisfying(BatchListenerFailedException.class, e -> {
                    assertThat(e.getIndex()).isEqualTo(1);
                    assertThat(e.getCause()).isInstanceOf(NonRetryableMessageException.class);
                });
        assertThat(released).containsExactly(a);
    }
}
