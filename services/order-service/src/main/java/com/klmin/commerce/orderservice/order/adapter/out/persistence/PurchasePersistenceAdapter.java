package com.klmin.commerce.orderservice.order.adapter.out.persistence;

import com.klmin.commerce.orderservice.order.application.port.out.LoadPurchasePort;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

@Component
class PurchasePersistenceAdapter implements LoadPurchasePort {

    private final JdbcClient jdbc;

    PurchasePersistenceAdapter(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public boolean existsCompletedLine(UUID userId, UUID productId) {
        return jdbc.sql("""
                        select exists (
                            select 1 from orders o join order_lines l on l.order_id = o.id
                            where o.user_id = :userId and o.status = 'COMPLETED' and o.cancel_requested_at is null
                              and l.product_id = :productId and l.cancellation_id is null)
                        """)
                .param("userId", userId)
                .param("productId", productId)
                .query(Boolean.class)
                .single();
    }
}
