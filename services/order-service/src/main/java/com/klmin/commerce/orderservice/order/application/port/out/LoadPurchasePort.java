package com.klmin.commerce.orderservice.order.application.port.out;

import java.util.UUID;

public interface LoadPurchasePort {

    boolean existsCompletedLine(UUID userId, UUID productId);
}
