package com.klmin.commerce.orderservice.order.application.service;

import com.klmin.commerce.orderservice.order.application.port.in.AnnounceProductSalesUseCase;
import com.klmin.commerce.orderservice.order.application.port.out.ProductSalesPort;
import com.klmin.commerce.orderservice.order.application.port.out.PublishSalesEventPort;
import com.klmin.commerce.orderservice.order.domain.ProductSales;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 판매 수량을 더하고 빼지 않고 매번 다시 센다. 기간이 지난 주문이 저절로 빠지고, 틀어진 값이 이어지지 않는다 (ADR 0064).
 * 상품마다 트랜잭션을 나누고 잠근 뒤에 세므로, 여러 인스턴스가 겹쳐도 한 번만 알린다
 */
@Service
class ProductSalesService implements AnnounceProductSalesUseCase {

    private final ProductSalesPort sales;
    private final PublishSalesEventPort events;
    private final TransactionTemplate transaction;
    private final Clock clock;
    private final Duration window;
    private final int batchSize;

    ProductSalesService(
            ProductSalesPort sales,
            PublishSalesEventPort events,
            TransactionTemplate transaction,
            Clock clock,
            @Value("${order.product-sales.window:30d}") Duration window,
            @Value("${order.product-sales.batch-size:500}") int batchSize) {
        this.sales = sales;
        this.events = events;
        this.transaction = transaction;
        this.clock = clock;
        this.window = window;
        this.batchSize = batchSize;
    }

    @Override
    public int announce() {
        Instant now = clock.instant();
        Instant since = now.minus(window);
        int announced = 0;
        for (UUID productId : sales.findOutdated(since, batchSize)) {
            if (Boolean.TRUE.equals(transaction.execute(status -> announceIfChanged(productId, since, now)))) {
                announced++;
            }
        }
        return announced;
    }

    private boolean announceIfChanged(UUID productId, Instant since, Instant now) {
        Optional<ProductSales> changed = sales.lock(productId).changedTo(sales.count(productId, since));
        changed.ifPresent(current -> {
            sales.save(current);
            events.salesChanged(current, now);
        });
        return changed.isPresent();
    }
}
