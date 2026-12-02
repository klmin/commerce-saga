package com.klmin.commerce.pointservice.point.adapter.out.persistence;

import com.klmin.commerce.pointservice.point.application.port.out.PointRefundPort;
import com.klmin.commerce.pointservice.point.domain.PointRefund;
import com.klmin.commerce.pointservice.point.domain.Points;
import com.klmin.commerce.pointservice.point.domain.UserId;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import java.sql.Timestamp;
import java.util.Optional;
import java.util.UUID;

/**
 * 포인트 부분 환불 기록 (point_refunds, ADR 0024). 한 번 쓰고 바뀌지 않는 기록이라 JPA 엔티티 없이 JdbcClient 로 읽고 쓴다.
 * 호출한 트랜잭션(잔액 증가·outbox)에 함께 참여한다.
 */
@Component
class PointRefundPersistenceAdapter implements PointRefundPort {

    private final JdbcClient jdbc;

    PointRefundPersistenceAdapter(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Optional<PointRefund> findByCancellationId(UUID cancellationId) {
        return jdbc.sql("""
                        select id, cancellation_id, order_id, user_id, amount, created_at
                        from point_refunds where cancellation_id = ?
                        """)
                .param(cancellationId)
                .query((rs, n) -> new PointRefund(rs.getObject("id", UUID.class),
                        rs.getObject("cancellation_id", UUID.class), rs.getObject("order_id", UUID.class),
                        UserId.of(rs.getObject("user_id", UUID.class)), Points.of(rs.getLong("amount")),
                        rs.getTimestamp("created_at").toInstant()))
                .optional();
    }

    @Override
    public Points sumAmountByOrderId(UUID orderId) {
        return Points.of(jdbc.sql("select coalesce(sum(amount), 0) from point_refunds where order_id = ?")
                .param(orderId)
                .query(Long.class)
                .single());
    }

    // cancellation_id 유니크 위반(같은 취소 건의 동시 처리)은 예외로 트랜잭션을 되돌린다 → 재처리 때 기록을 보고 같은 응답
    @Override
    public void insert(PointRefund refund) {
        jdbc.sql("""
                        insert into point_refunds (id, cancellation_id, order_id, user_id, amount, created_at)
                        values (?, ?, ?, ?, ?, ?)
                        """)
                .params(refund.id(), refund.cancellationId(), refund.orderId(), refund.userId().value(),
                        refund.amount().value(), Timestamp.from(refund.createdAt()))
                .update();
    }
}
