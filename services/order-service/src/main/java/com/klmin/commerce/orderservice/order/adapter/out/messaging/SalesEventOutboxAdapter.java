package com.klmin.commerce.orderservice.order.adapter.out.messaging;

import com.klmin.commerce.contract.Topics;
import com.klmin.commerce.contract.sales.ProductSalesChanged;
import com.klmin.commerce.orderservice.order.application.port.out.PublishSalesEventPort;
import com.klmin.commerce.orderservice.order.domain.ProductSales;
import com.klmin.commerce.outbox.OutboxWriter;
import java.time.Instant;
import org.springframework.stereotype.Component;

/** 판매 이벤트를 outbox 에 저장한다. 메시지 키 = 상품 id (ADR 0064) */
@Component
class SalesEventOutboxAdapter implements PublishSalesEventPort {

    private final OutboxWriter outbox;

    SalesEventOutboxAdapter(OutboxWriter outbox) {
        this.outbox = outbox;
    }

    @Override
    public void salesChanged(ProductSales sales, Instant occurredAt) {
        outbox.append(
                Topics.SALES_EVENTS,
                sales.productId().toString(),
                ProductSalesChanged.TYPE,
                new ProductSalesChanged(sales.productId(), sales.quantity(), sales.version(), occurredAt));
    }
}
