package com.klmin.commerce.orderservice.order.adapter.out.persistence;

import com.klmin.commerce.orderservice.order.application.port.out.ProductSalesPort;
import com.klmin.commerce.orderservice.order.domain.ProductSales;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

@Component
class ProductSalesPersistenceAdapter implements ProductSalesPort {

    /** 완료된 주문의 줄. 취소·반품이 끝난 줄은 뺀다. 매출 장부(V15)와 달리 산 때가 기간 안인지만 본다 */
    private static final String SOLD = """
            from orders o
            join order_lines l on l.order_id = o.id
            left join order_cancellations c on c.id = l.cancellation_id
            where o.completed_at >= :since and c.completed_at is null
            """;

    private final JdbcClient jdbc;

    ProductSalesPersistenceAdapter(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public List<UUID> findOutdated(Instant since, int limit) {
        return jdbc.sql("select product_id from (select l.product_id, sum(l.quantity) as quantity " + SOLD + """
                        group by l.product_id) now
                        full join product_sales announced using (product_id)
                        where coalesce(now.quantity, 0) <> coalesce(announced.quantity, 0)
                        order by product_id limit :limit
                        """)
                .param("since", Timestamp.from(since))
                .param("limit", limit)
                .query(UUID.class)
                .list();
    }

    // 바꾸는 값이 없어도 update 라서 있던 행도 잠기고, 먼저 잠근 트랜잭션이 커밋한 값을 돌려받는다
    @Override
    public ProductSales lock(UUID productId) {
        return jdbc.sql("""
                        insert into product_sales (product_id) values (:productId)
                        on conflict (product_id) do update set product_id = excluded.product_id
                        returning quantity, version
                        """)
                .param("productId", productId)
                .query((rs, n) -> new ProductSales(productId, rs.getLong("quantity"), rs.getLong("version")))
                .single();
    }

    @Override
    public long count(UUID productId, Instant since) {
        return jdbc.sql("select coalesce(sum(l.quantity), 0) " + SOLD + " and l.product_id = :productId")
                .param("since", Timestamp.from(since))
                .param("productId", productId)
                .query(Long.class)
                .single();
    }

    @Override
    public void save(ProductSales sales) {
        jdbc.sql("update product_sales set quantity = :quantity, version = :version where product_id = :productId")
                .param("quantity", sales.quantity())
                .param("version", sales.version())
                .param("productId", sales.productId())
                .update();
    }
}
