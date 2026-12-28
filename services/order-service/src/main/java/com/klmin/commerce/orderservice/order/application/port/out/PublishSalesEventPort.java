package com.klmin.commerce.orderservice.order.application.port.out;

import com.klmin.commerce.orderservice.order.domain.ProductSales;
import java.time.Instant;

public interface PublishSalesEventPort {

    void salesChanged(ProductSales sales, Instant occurredAt);
}
