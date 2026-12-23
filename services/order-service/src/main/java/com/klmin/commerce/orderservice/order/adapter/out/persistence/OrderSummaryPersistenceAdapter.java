package com.klmin.commerce.orderservice.order.adapter.out.persistence;

import com.klmin.commerce.orderservice.order.application.port.in.OrderSummaryResult;
import com.klmin.commerce.orderservice.order.application.port.out.LoadOrderSummariesPort;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * 주문 목록은 DTO 로 바로 읽는다 (조회는 애그리거트를 거치지 않음). 주문 한 쪽 + 그 주문들의 줄을 한 번에 = 쿼리 2개.
 * 인덱스 (user_id, id) (V6) 로 사용자 주문을 id 내림차순으로 읽는다. 결제 대기인지는 Saga 상태(order_sagas, 기본 키가 order_id)로 안다.
 */
@Component
class OrderSummaryPersistenceAdapter implements LoadOrderSummariesPort {

    private static final String ORDERS = """
            select o.id, o.status, o.total_amount, o.point_amount, o.coupon_discount, o.cancel_reason, o.created_at,
                   o.updated_at, o.cancel_requested_at, s.state = 'AWAITING_PAYMENT' as awaiting_payment
            from orders o
            left join order_sagas s on s.order_id = o.id
            where o.user_id = :userId and (cast(:before as uuid) is null or o.id < :before)
            order by o.id desc
            limit :size
            """;

    private static final String LINES = """
            select order_id, product_id, quantity, unit_price, cancellation_id, discount_share
            from order_lines
            where order_id = any(:orderIds)
            order by order_id, line_no
            """;

    private final JdbcClient jdbc;

    OrderSummaryPersistenceAdapter(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public List<OrderSummaryResult> findByUser(UUID userId, UUID before, int size) {
        List<Row> rows = jdbc.sql(ORDERS)
                .param("userId", userId)
                .param("before", before)
                .param("size", size)
                .query(OrderSummaryPersistenceAdapter::row)
                .list();
        if (rows.isEmpty()) {
            return List.of();
        }
        Map<UUID, List<OrderSummaryResult.Line>> lines = new HashMap<>();
        jdbc.sql(LINES)
                .param("orderIds", rows.stream().map(Row::id).toArray(UUID[]::new))
                .query(rs -> {
                    lines.computeIfAbsent(rs.getObject("order_id", UUID.class), k -> new ArrayList<>())
                            .add(new OrderSummaryResult.Line(rs.getObject("product_id", UUID.class), rs.getInt("quantity"),
                                    rs.getLong("unit_price"), rs.getObject("cancellation_id", UUID.class),
                                    rs.getLong("discount_share")));
                });
        return rows.stream()
                .map(r -> new OrderSummaryResult(r.id(), r.status(), r.totalAmount(), r.pointAmount(), r.cancelReason(),
                        lines.getOrDefault(r.id(), List.of()), r.createdAt(), r.updatedAt(), r.cancelRequestedAt(),
                        r.couponDiscount(), r.awaitingPayment()))
                .toList();
    }

    private static Row row(ResultSet rs, int n) throws SQLException {
        return new Row(rs.getObject("id", UUID.class), rs.getString("status"), rs.getLong("total_amount"),
                rs.getLong("point_amount"), rs.getLong("coupon_discount"), rs.getString("cancel_reason"),
                rs.getTimestamp("created_at").toInstant(), rs.getTimestamp("updated_at").toInstant(),
                Optional.ofNullable(rs.getTimestamp("cancel_requested_at")).map(Timestamp::toInstant).orElse(null),
                rs.getBoolean("awaiting_payment"));
    }

    private record Row(UUID id, String status, long totalAmount, long pointAmount, long couponDiscount,
                       String cancelReason,
                       Instant createdAt, Instant updatedAt, Instant cancelRequestedAt,
                       boolean awaitingPayment) {
    }
}
