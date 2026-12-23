package com.klmin.commerce.orderservice.order.adapter.out.persistence;

import com.klmin.commerce.orderservice.order.application.port.in.OrderRefundResult;
import com.klmin.commerce.orderservice.order.application.port.in.RecordRefundCommand;
import com.klmin.commerce.orderservice.order.application.port.out.OrderRefundPort;
import com.klmin.commerce.orderservice.order.domain.RefundStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** order_refunds ((order_id, refund_id) PK). 전체 환불은 refund_id 자리에 주문 id 를 넣고, 읽을 때 null 로 되돌린다 */
@Component
class OrderRefundPersistenceAdapter implements OrderRefundPort {

    // REFUNDED 는 끝이다. DLT 재처리로 늦게 온 앞 이벤트가 끝난 환불을 되돌리지 않는다
    private static final String UPSERT = """
            insert into order_refunds (order_id, refund_id, amount, status, reason, updated_at)
            values (?, ?, ?, ?, ?, ?)
            on conflict (order_id, refund_id) do update
                set amount = excluded.amount, status = excluded.status, reason = excluded.reason,
                    updated_at = excluded.updated_at
                where order_refunds.status <> 'REFUNDED'
            """;

    // refund_id 는 UUIDv7 이라 취소 건 순서다. 소유권은 주문으로 확인한다 (ADR 0008)
    private static final String FIND = """
            select nullif(r.refund_id, r.order_id) as cancellation_id, r.amount, r.status, r.updated_at
            from order_refunds r join orders o on o.id = r.order_id
            where r.order_id = ? and o.user_id = ?
            order by r.refund_id
            """;

    private final JdbcClient jdbc;

    OrderRefundPersistenceAdapter(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public boolean record(RecordRefundCommand refund, Instant now) {
        UUID refundId = Optional.ofNullable(refund.cancellationId()).orElse(refund.orderId());
        return jdbc.sql(UPSERT)
                .params(refund.orderId(), refundId, refund.amount(), refund.status().name(), refund.reason(),
                        Timestamp.from(now))
                .update() == 1;
    }

    @Override
    public List<OrderRefundResult> findByOrder(UUID orderId, UUID userId) {
        return jdbc.sql(FIND)
                .params(orderId, userId)
                .query((rs, n) -> new OrderRefundResult(rs.getObject("cancellation_id", UUID.class),
                        rs.getLong("amount"), RefundStatus.valueOf(rs.getString("status")),
                        rs.getTimestamp("updated_at").toInstant()))
                .list();
    }
}
