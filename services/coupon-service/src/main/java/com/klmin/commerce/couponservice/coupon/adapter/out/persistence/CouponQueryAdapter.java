package com.klmin.commerce.couponservice.coupon.adapter.out.persistence;

import com.klmin.commerce.couponservice.coupon.application.port.in.AdminCouponResult;
import com.klmin.commerce.couponservice.coupon.application.port.in.ClaimableCouponResult;
import com.klmin.commerce.couponservice.coupon.application.port.in.MyCouponResult;
import com.klmin.commerce.couponservice.coupon.application.port.out.CouponQueryPort;
import com.klmin.commerce.couponservice.coupon.domain.IssueMethod;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/** 쿠폰 조회 (DTO 직접 조회) */
@Component
class CouponQueryAdapter implements CouponQueryPort {

    private static final String CLAIMABLE = """
            select c.id, c.name, c.discount_amount, c.min_order_amount,
                   c.total_quantity - c.issued_quantity as remaining, c.issue_ends_at, c.expires_at,
                   exists (select 1 from user_coupons u where u.coupon_id = c.id and u.user_id = ?) as claimed
              from coupons c
             where c.issue_method = 'CLAIM' and c.issue_starts_at <= ? and ? < c.issue_ends_at
             order by c.issue_ends_at, c.id
             limit 100
            """;

    private static final String MINE = """
            select u.id, u.coupon_id, c.name, c.discount_amount, c.min_order_amount, c.expires_at,
                   u.status, u.used_order_id, u.issued_at, u.used_at
              from user_coupons u join coupons c on c.id = u.coupon_id
            """;

    private static final String ADMIN = """
            select c.id, c.name, c.discount_amount, c.min_order_amount, c.total_quantity, c.issued_quantity,
                   (select count(*) from user_coupons u where u.coupon_id = c.id and u.status = 'USED') as used,
                   c.issue_starts_at, c.issue_ends_at, c.expires_at, c.created_at, c.issue_method
              from coupons c
            """;

    // 여러 장이면 모든 가입 처리가 같은 순서로 행을 잠그게 id 순으로 준다
    private static final String SIGNUP = """
            select id from coupons
             where issue_method = 'SIGNUP' and issue_starts_at <= ? and ? < issue_ends_at
             order by id
            """;

    private final JdbcClient jdbc;

    CouponQueryAdapter(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public List<ClaimableCouponResult> findClaimable(UUID userId, Instant now) {
        Timestamp at = Timestamp.from(now);
        return jdbc.sql(CLAIMABLE)
                .params(userId, at, at)
                .query((rs, i) -> new ClaimableCouponResult(
                        rs.getObject("id", UUID.class),
                        rs.getString("name"),
                        rs.getLong("discount_amount"),
                        rs.getLong("min_order_amount"),
                        rs.getInt("remaining"),
                        instant(rs, "issue_ends_at"),
                        instant(rs, "expires_at"),
                        rs.getBoolean("claimed")))
                .list();
    }

    @Override
    public List<MyCouponResult> findMine(UUID userId) {
        return jdbc.sql(MINE + " where u.user_id = ? order by u.id desc limit 100")
                .param(userId)
                .query(CouponQueryAdapter::mine)
                .list();
    }

    @Override
    public Optional<MyCouponResult> findMine(UUID userId, UUID couponId) {
        return jdbc.sql(MINE + " where u.user_id = ? and u.coupon_id = ?")
                .params(userId, couponId)
                .query(CouponQueryAdapter::mine)
                .optional();
    }

    @Override
    public List<UUID> findSignupCouponIds(Instant registeredAt) {
        Timestamp at = Timestamp.from(registeredAt);
        return jdbc.sql(SIGNUP).params(at, at).query(UUID.class).list();
    }

    @Override
    public List<AdminCouponResult> findAllForAdmin() {
        return jdbc.sql(ADMIN + " order by c.id desc limit 200")
                .query(CouponQueryAdapter::admin)
                .list();
    }

    private static MyCouponResult mine(ResultSet rs, int row) throws SQLException {
        return new MyCouponResult(
                rs.getObject("id", UUID.class),
                rs.getObject("coupon_id", UUID.class),
                rs.getString("name"),
                rs.getLong("discount_amount"),
                rs.getLong("min_order_amount"),
                instant(rs, "expires_at"),
                rs.getString("status"),
                rs.getObject("used_order_id", UUID.class),
                instant(rs, "issued_at"),
                instant(rs, "used_at"));
    }

    private static AdminCouponResult admin(ResultSet rs, int row) throws SQLException {
        return new AdminCouponResult(
                rs.getObject("id", UUID.class),
                rs.getString("name"),
                rs.getLong("discount_amount"),
                rs.getLong("min_order_amount"),
                rs.getInt("total_quantity"),
                rs.getInt("issued_quantity"),
                rs.getLong("used"),
                instant(rs, "issue_starts_at"),
                instant(rs, "issue_ends_at"),
                instant(rs, "expires_at"),
                instant(rs, "created_at"),
                IssueMethod.valueOf(rs.getString("issue_method")));
    }

    private static Instant instant(ResultSet rs, String column) throws SQLException {
        Timestamp t = rs.getTimestamp(column);
        return t == null ? null : t.toInstant();
    }
}
