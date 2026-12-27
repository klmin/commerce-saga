package com.klmin.commerce.couponservice.post.adapter.out.persistence;

import com.klmin.commerce.couponservice.post.application.port.in.AdminPostResult;
import com.klmin.commerce.couponservice.post.application.port.in.PostResult;
import com.klmin.commerce.couponservice.post.application.port.out.PostPort;
import com.klmin.commerce.couponservice.post.domain.BannerTone;
import com.klmin.commerce.couponservice.post.domain.Placement;
import com.klmin.commerce.couponservice.post.domain.PostContent;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/** 게시물 저장·조회. 쿠폰 조건은 같은 DB 의 coupons 에서 함께 읽는다 */
@Component
class PostPersistenceAdapter implements PostPort {

    // 자리마다 100개까지. 공지가 쌓여도 이벤트·배너가 밀려 나가지 않는다
    private static final String SHOWING = """
            select p.id, p.placement, p.title, p.description, p.link_path, p.tone, p.starts_at, p.ends_at, p.coupon_id,
                   c.discount_amount, c.min_order_amount, c.total_quantity - c.issued_quantity as remaining,
                   c.issue_method = 'SIGNUP' as signup
              from (select *, row_number() over (partition by placement order by sort_order, starts_at desc, id desc) as nth
                      from posts
                     where enabled and starts_at <= :now and :now < ends_at) p
              left join coupons c on c.id = p.coupon_id
             where p.nth <= 100
             order by p.sort_order, p.starts_at desc, p.id desc
            """;

    private static final String ADMIN = """
            select id, placement, title, description, coupon_id, link_path, tone, enabled, sort_order, starts_at, ends_at
              from posts
            """;

    private final JdbcClient jdbc;

    PostPersistenceAdapter(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public void insert(UUID postId, PostContent content, Instant now) {
        bind(jdbc.sql("""
                insert into posts (id, placement, title, description, coupon_id, link_path, tone, enabled, sort_order,
                                   starts_at, ends_at, created_at)
                values (:id, :placement, :title, :description, :couponId, :linkPath, :tone, true, :sortOrder,
                        :startsAt, :endsAt, :now)
                """), postId, content).param("now", Timestamp.from(now)).update();
    }

    @Override
    public boolean update(UUID postId, PostContent content) {
        return bind(jdbc.sql("""
                update posts
                   set placement = :placement, title = :title, description = :description, coupon_id = :couponId,
                       link_path = :linkPath, tone = :tone, sort_order = :sortOrder, starts_at = :startsAt,
                       ends_at = :endsAt
                 where id = :id
                """), postId, content).update() == 1;
    }

    @Override
    public boolean updateEnabled(UUID postId, boolean enabled) {
        return jdbc.sql("update posts set enabled = ? where id = ?")
                        .params(enabled, postId)
                        .update()
                == 1;
    }

    @Override
    public boolean couponExists(UUID couponId) {
        return jdbc.sql("select exists (select 1 from coupons where id = ?)")
                .param(couponId)
                .query(Boolean.class)
                .single();
    }

    @Override
    public Optional<AdminPostResult> find(UUID postId) {
        return jdbc.sql(ADMIN + " where id = ?")
                .param(postId)
                .query(PostPersistenceAdapter::admin)
                .optional();
    }

    // 여기 없는 게시물은 끌 수도 없으므로 자르지 않는다. 관리자가 손으로 올리는 것이라 많지 않다
    @Override
    public List<AdminPostResult> findAll() {
        return jdbc.sql(ADMIN + " order by placement, sort_order, id")
                .query(PostPersistenceAdapter::admin)
                .list();
    }

    @Override
    public List<PostResult> findShowing(Instant now) {
        return jdbc.sql(SHOWING)
                .param("now", Timestamp.from(now))
                .query(PostPersistenceAdapter::showing)
                .list();
    }

    private static JdbcClient.StatementSpec bind(JdbcClient.StatementSpec sql, UUID postId, PostContent content) {
        return sql.param("id", postId)
                .param("placement", content.placement().name())
                .param("title", content.title())
                .param("description", content.description())
                .param("couponId", content.couponId())
                .param("linkPath", content.linkPath())
                .param("tone", content.tone() == null ? null : content.tone().name())
                .param("sortOrder", content.sortOrder())
                .param("startsAt", Timestamp.from(content.startsAt()))
                .param("endsAt", Timestamp.from(content.endsAt()));
    }

    private static PostResult showing(ResultSet rs, int row) throws SQLException {
        UUID couponId = rs.getObject("coupon_id", UUID.class);
        return new PostResult(
                rs.getObject("id", UUID.class),
                Placement.valueOf(rs.getString("placement")),
                rs.getString("title"),
                rs.getString("description"),
                rs.getString("link_path"),
                tone(rs),
                rs.getTimestamp("starts_at").toInstant(),
                rs.getTimestamp("ends_at").toInstant(),
                couponId == null
                        ? null
                        : new PostResult.Coupon(
                                couponId,
                                rs.getLong("discount_amount"),
                                rs.getLong("min_order_amount"),
                                rs.getInt("remaining"),
                                rs.getBoolean("signup")));
    }

    private static AdminPostResult admin(ResultSet rs, int row) throws SQLException {
        return new AdminPostResult(
                rs.getObject("id", UUID.class),
                Placement.valueOf(rs.getString("placement")),
                rs.getString("title"),
                rs.getString("description"),
                rs.getObject("coupon_id", UUID.class),
                rs.getString("link_path"),
                tone(rs),
                rs.getBoolean("enabled"),
                rs.getInt("sort_order"),
                rs.getTimestamp("starts_at").toInstant(),
                rs.getTimestamp("ends_at").toInstant());
    }

    private static BannerTone tone(ResultSet rs) throws SQLException {
        String tone = rs.getString("tone");
        return tone == null ? null : BannerTone.valueOf(tone);
    }
}
