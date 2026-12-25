package com.klmin.commerce.orderservice.order.application.service;

import com.klmin.commerce.orderservice.order.application.port.in.CheckPurchaseUseCase;
import com.klmin.commerce.orderservice.order.application.port.out.LoadPurchasePort;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class PurchaseService implements CheckPurchaseUseCase {

    private final LoadPurchasePort purchases;

    PurchaseService(LoadPurchasePort purchases) {
        this.purchases = purchases;
    }

    @Override
    @Transactional(readOnly = true)
    public boolean hasPurchased(UUID userId, UUID productId) {
        return purchases.existsCompletedLine(userId, productId);
    }
}
