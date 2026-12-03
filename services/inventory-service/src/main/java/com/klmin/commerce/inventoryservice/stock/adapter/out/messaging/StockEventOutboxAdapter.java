package com.klmin.commerce.inventoryservice.stock.adapter.out.messaging;

import com.klmin.commerce.contract.Topics;
import com.klmin.commerce.contract.inventory.StockAvailabilityChanged;
import com.klmin.commerce.inventoryservice.stock.application.port.out.PublishStockEventPort;
import com.klmin.commerce.inventoryservice.stock.domain.AvailabilityChange;
import com.klmin.commerce.outbox.OutboxWriter;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.UUID;

/** 재고 이벤트를 outbox 에 저장한다. 메시지 키 = 상품 id (ADR 0025) */
@Component
class StockEventOutboxAdapter implements PublishStockEventPort {

    private final OutboxWriter outboxWriter;

    StockEventOutboxAdapter(OutboxWriter outboxWriter) {
        this.outboxWriter = outboxWriter;
    }

    @Override
    public void availabilityChanged(AvailabilityChange change, Instant occurredAt) {
        UUID productId = change.productId().value();
        outboxWriter.append(Topics.INVENTORY_EVENTS, productId.toString(), StockAvailabilityChanged.TYPE,
                new StockAvailabilityChanged(productId, change.inStock(), change.version(), occurredAt));
    }
}
