package com.klmin.commerce.inventoryservice.stock.adapter.in.messaging;

import com.klmin.commerce.contract.Topics;
import com.klmin.commerce.contract.inventory.ReleaseStock;
import com.klmin.commerce.contract.inventory.ReserveStock;
import com.klmin.commerce.contract.inventory.ReturnStock;
import com.klmin.commerce.contract.inventory.ReturnStockLines;
import com.klmin.commerce.inventoryservice.common.error.NonRetryableMessageException;
import com.klmin.commerce.inventoryservice.stock.application.StockLinesReturnRejectedException;
import com.klmin.commerce.inventoryservice.stock.application.port.in.ReleaseStockUseCase;
import com.klmin.commerce.inventoryservice.stock.application.port.in.ReserveStockCommand;
import com.klmin.commerce.inventoryservice.stock.application.port.in.ReserveStockUseCase;
import com.klmin.commerce.inventoryservice.stock.application.port.in.ReturnStockLinesCommand;
import com.klmin.commerce.inventoryservice.stock.application.port.in.ReturnStockLinesUseCase;
import com.klmin.commerce.inventoryservice.stock.application.port.in.ReturnStockUseCase;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

import java.util.HashSet;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * inventory.command 커맨드 하나의 처리 (ReserveStock, ReleaseStock, ReturnStock, ReturnStockLines). 구독은
 * {@link InventoryCommandBatchListener} 가 하고, 묶음이면 한 트랜잭션 안에서 이 처리를 차례로 부른다 (ADR 0027).
 * 부분 취소의 줄 반환은 줄마다 취소 건을 남겨 같은 줄을 두 번 들이지 않는다 (ADR 0024). 처리 중 일시 오류는 복구될 때까지 재시도하고,
 * 재시도해도 같은 오류(본문·헤더 이상)는 NonRetryableMessageException 으로 DLT 에 보존된다 (KafkaErrorHandlingConfig).
 * 같은 메시지의 재전달은 processed_message(id 헤더)로, 내용이 같은 다른 메시지는 주문별 예약 기록(stock_reservations)으로
 * 걸러져 재고가 두 번 잡히거나 풀리지 않는다 (ADR 0006).
 */
@Component
class InventoryCommandListener {

    private final ReserveStockUseCase reserveStockUseCase;
    private final ReleaseStockUseCase releaseStockUseCase;
    private final ReturnStockUseCase returnStockUseCase;
    private final ReturnStockLinesUseCase returnStockLinesUseCase;
    private final JsonMapper json;

    InventoryCommandListener(ReserveStockUseCase reserveStockUseCase, ReleaseStockUseCase releaseStockUseCase,
                             ReturnStockUseCase returnStockUseCase, ReturnStockLinesUseCase returnStockLinesUseCase,
                             JsonMapper json) {
        this.reserveStockUseCase = reserveStockUseCase;
        this.releaseStockUseCase = releaseStockUseCase;
        this.returnStockUseCase = returnStockUseCase;
        this.returnStockLinesUseCase = returnStockLinesUseCase;
        this.json = json;
    }

    /**
     * 이 커맨드가 건드릴 재고 행을 모은다 (커맨드 묶음이 처리 전에 productId 순서로 먼저 잠그려고, ADR 0027). 본문에 상품이 있으면
     * 상품을, 주문만 있으면 주문을 넣는다. 읽을 수 없는 메시지는 건너뛴다: 처리({@link #onMessage})에서 같은 이유로 실패해
     * 묶음이 한 건씩으로 다시 돌고, 거기서 DLT 로 간다
     */
    void collectLocks(ConsumerRecord<String, String> record, Set<UUID> productIds, Set<UUID> orderIds) {
        try {
            switch (Messages.type(record)) {
                case ReserveStock.TYPE -> {
                    ReserveStock command = Messages.read(json, record, ReserveStock.class);
                    if (command.lines() != null) {
                        command.lines().stream().filter(l -> l != null && l.productId() != null)
                                .forEach(l -> productIds.add(l.productId()));
                    }
                }
                case ReturnStockLines.TYPE -> {
                    ReturnStockLines command = Messages.read(json, record, ReturnStockLines.class);
                    if (command.productIds() != null) {
                        command.productIds().stream().filter(Objects::nonNull).forEach(productIds::add);
                    }
                }
                case ReleaseStock.TYPE -> {
                    UUID orderId = Messages.read(json, record, ReleaseStock.class).orderId();
                    if (orderId != null) {
                        orderIds.add(orderId);
                    }
                }
                case ReturnStock.TYPE -> {
                    UUID orderId = Messages.read(json, record, ReturnStock.class).orderId();
                    if (orderId != null) {
                        orderIds.add(orderId);
                    }
                }
                case null, default -> {
                }
            }
        } catch (RuntimeException e) {
            // 본문 이상은 처리에서 다시 드러난다 (위 설명)
        }
    }

    // 커맨드 하나를 처리한다. 토픽 구독은 InventoryCommandBatchListener 가 묶음으로 받아 이 메서드를 부른다 (ADR 0027)
    void onMessage(ConsumerRecord<String, String> record) {
        // 커맨드 토픽에는 계약에 정한 타입만 온다. 헤더가 없거나 모르는 타입이면 DLT 로 보존한다
        String type = Messages.type(record);
        switch (type) {
            case ReserveStock.TYPE -> {
                ReserveStock command = Messages.read(json, record, ReserveStock.class);
                Messages.requireOrderId(command.orderId(), record);
                reserveStockUseCase.reserve(Messages.messageId(record),
                        new ReserveStockCommand(command.orderId(), command.lines().stream()
                                .map(l -> new ReserveStockCommand.Line(l.productId(), l.quantity()))
                                .toList()));
            }
            case ReleaseStock.TYPE -> {
                ReleaseStock command = Messages.read(json, record, ReleaseStock.class);
                releaseStockUseCase.release(Messages.messageId(record),
                        Messages.requireOrderId(command.orderId(), record));
            }
            case ReturnStock.TYPE -> {
                ReturnStock command = Messages.read(json, record, ReturnStock.class);
                returnStockUseCase.returnStock(Messages.messageId(record),
                        Messages.requireOrderId(command.orderId(), record));
            }
            case ReturnStockLines.TYPE -> {
                ReturnStockLines command = Messages.read(json, record, ReturnStockLines.class);
                // 취소 건 id 와 줄(상품 id, 비어 있지 않고 중복 없음)은 order 가 항상 채운다 (ADR 0024)
                if (command.cancellationId() == null) {
                    throw new NonRetryableMessageException(
                            "ReturnStockLines cancellationId missing: " + Messages.describe(record));
                }
                if (command.productIds() == null || command.productIds().isEmpty()
                        || command.productIds().contains(null)
                        || new HashSet<>(command.productIds()).size() != command.productIds().size()) {
                    throw new NonRetryableMessageException(
                            "invalid ReturnStockLines productIds: " + Messages.describe(record));
                }
                UUID messageId = Messages.messageId(record);
                try {
                    returnStockLinesUseCase.returnLines(messageId, new ReturnStockLinesCommand(
                            Messages.requireOrderId(command.orderId(), record), command.cancellationId(),
                            command.productIds()));
                } catch (StockLinesReturnRejectedException e) {
                    // 예약 기록과 맞지 않는 데이터 불일치. 다시 처리해도 같으므로 DLT 에 보존한다
                    throw new NonRetryableMessageException(e.getMessage() + ": " + Messages.describe(record));
                }
            }
            case null -> throw new NonRetryableMessageException("type header missing: " + Messages.describe(record));
            default -> throw new NonRetryableMessageException(
                    "unknown type " + type + ": " + Messages.describe(record));
        }
    }
}
