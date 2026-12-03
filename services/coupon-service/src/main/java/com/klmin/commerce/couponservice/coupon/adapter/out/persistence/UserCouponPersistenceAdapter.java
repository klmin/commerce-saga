package com.klmin.commerce.couponservice.coupon.adapter.out.persistence;

import com.klmin.commerce.couponservice.coupon.application.port.out.UserCouponPort;
import com.klmin.commerce.couponservice.coupon.domain.UserCoupon;
import com.klmin.commerce.couponservice.coupon.domain.UserCouponStatus;
import com.klmin.commerce.couponservice.coupon.domain.UserId;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

/**
 * 받은 쿠폰. 사용·복원을 조건부 UPDATE 로 바꾸므로 JPA 엔티티 없이 JDBC 로 다룬다
 * (같은 트랜잭션에서 JPA 가 읽어 둔 값과 어긋나지 않게)
 */
@Component
class UserCouponPersistenceAdapter implements UserCouponPort {

    private static final String SELECT = """
            select id, coupon_id, user_id, status, used_order_id, issued_at, used_at from user_coupons where id = ?
            """;

    // 같은 (coupon_id, user_id) 가 동시에 들어오면 뒤쪽이 앞쪽 커밋을 기다렸다가 0건이 된다
    private static final String INSERT = """
            insert into user_coupons (id, coupon_id, user_id, status, issued_at) values (?, ?, ?, ?, ?)
            on conflict (coupon_id, user_id) do nothing
            """;

    private static final String MARK_USED = """
            update user_coupons set status = 'USED', used_order_id = ?, used_at = ?
             where id = ? and status = 'ISSUED'
            """;

    private static final String MARK_RESTORED = """
            update user_coupons set status = 'ISSUED', used_order_id = null, used_at = null
             where id = ? and status = 'USED' and used_order_id = ?
            """;

    private final JdbcClient jdbc;

    UserCouponPersistenceAdapter(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Optional<UserCoupon> findById(UUID userCouponId) {
        return jdbc.sql(SELECT).param(userCouponId).query(UserCouponPersistenceAdapter::map).optional();
    }

    @Override
    public boolean insertIfAbsent(UserCoupon c) {
        return jdbc.sql(INSERT).params(c.id(), c.couponId(), c.userId().value(), c.status().name(),
                Timestamp.from(c.issuedAt())).update() == 1;
    }

    @Override
    public boolean markUsed(UUID userCouponId, UUID orderId, Instant now) {
        return jdbc.sql(MARK_USED).params(orderId, Timestamp.from(now), userCouponId).update() == 1;
    }

    @Override
    public boolean markRestored(UUID userCouponId, UUID orderId) {
        return jdbc.sql(MARK_RESTORED).params(userCouponId, orderId).update() == 1;
    }

    private static UserCoupon map(ResultSet rs, int row) throws SQLException {
        Timestamp usedAt = rs.getTimestamp("used_at");
        return UserCoupon.restore(rs.getObject("id", UUID.class), rs.getObject("coupon_id", UUID.class),
                UserId.of(rs.getObject("user_id", UUID.class)), UserCouponStatus.valueOf(rs.getString("status")),
                rs.getObject("used_order_id", UUID.class), rs.getTimestamp("issued_at").toInstant(),
                usedAt == null ? null : usedAt.toInstant());
    }
}
