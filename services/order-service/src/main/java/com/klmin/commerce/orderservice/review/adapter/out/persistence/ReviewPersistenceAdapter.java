package com.klmin.commerce.orderservice.review.adapter.out.persistence;

import com.klmin.commerce.orderservice.review.application.port.in.RatingResult;
import com.klmin.commerce.orderservice.review.application.port.in.ReviewResult;
import com.klmin.commerce.orderservice.review.application.port.out.ReviewPort;
import com.klmin.commerce.orderservice.review.domain.ReviewContent;
import com.klmin.commerce.orderservice.review.domain.ReviewCursor;
import com.klmin.commerce.orderservice.review.domain.ReviewReply;
import com.klmin.commerce.orderservice.review.domain.ReviewSort;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

@Component
class ReviewPersistenceAdapter implements ReviewPort {

    private static final String COLUMNS =
            "id, product_id, user_id, rating, body, created_at, updated_at, hidden_at is not null as hidden, reply_body, replied_at,"
                    + " (select count(*) from review_helpfuls h where h.review_id = reviews.id) as helpful";

    private final JdbcClient jdbc;

    ReviewPersistenceAdapter(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public List<RatingResult> ratings(Set<UUID> productIds) {
        return jdbc.sql("""
                        select product_id, count(*) filter (where body <> '') as reviews,
                               count(*) filter (where rating = 1) as r1, count(*) filter (where rating = 2) as r2,
                               count(*) filter (where rating = 3) as r3, count(*) filter (where rating = 4) as r4,
                               count(*) filter (where rating = 5) as r5
                        from reviews where product_id = any(:ids) and hidden_at is null
                        group by product_id
                        """)
                .param("ids", productIds.toArray(UUID[]::new))
                .query((rs, n) -> new RatingResult(
                        rs.getObject("product_id", UUID.class),
                        List.of(
                                rs.getLong("r1"),
                                rs.getLong("r2"),
                                rs.getLong("r3"),
                                rs.getLong("r4"),
                                rs.getLong("r5")),
                        rs.getLong("reviews")))
                .list();
    }

    @Override
    public List<ReviewResult> findVisible(UUID productId, ReviewSort sort, long offset, int limit) {
        return jdbc.sql("select " + COLUMNS + " from reviews where product_id = ? and body <> '' and hidden_at is null"
                        + " order by " + (sort == ReviewSort.HELPFUL ? "helpful desc, " : "")
                        + "created_at desc, id limit ? offset ?")
                .params(productId, limit, offset)
                .query(ReviewPersistenceAdapter::review)
                .list();
    }

    // idx_reviews_product_id_created_at 을 그 자리부터 읽는다. 같은 시각이면 id 오름차순이라 부등호가 엇갈린다
    @Override
    public List<ReviewResult> findLatestAfter(UUID productId, ReviewCursor after, int limit) {
        return jdbc.sql("select " + COLUMNS + " from reviews where product_id = :productId and body <> ''"
                        + " and hidden_at is null and created_at <= :at and (created_at < :at or id > :id)"
                        + " order by created_at desc, id limit :limit")
                .param("productId", productId)
                .param("at", Timestamp.from(after.createdAt()))
                .param("id", after.id())
                .param("limit", limit)
                .query(ReviewPersistenceAdapter::review)
                .list();
    }

    @Override
    public List<ReviewResult> findAll(long offset, int limit) {
        return jdbc.sql("select " + COLUMNS + " from reviews order by updated_at desc, id limit ? offset ?")
                .params(limit, offset)
                .query(ReviewPersistenceAdapter::review)
                .list();
    }

    @Override
    public Optional<ReviewResult> find(UUID userId, UUID productId) {
        return jdbc.sql("select " + COLUMNS + " from reviews where product_id = ? and user_id = ?")
                .params(productId, userId)
                .query(ReviewPersistenceAdapter::review)
                .optional();
    }

    @Override
    public Optional<ReviewResult> save(UUID newId, UUID userId, UUID productId, ReviewContent content, Instant now) {
        return jdbc.sql("""
                        insert into reviews (id, product_id, user_id, rating, body, created_at, updated_at)
                        values (:id, :productId, :userId, :rating, :body, :now, :now)
                        on conflict (product_id, user_id) do update
                            set rating = excluded.rating, body = excluded.body, updated_at = excluded.updated_at
                            where reviews.hidden_at is null
                        returning
                        """ + " " + COLUMNS)
                .param("id", newId)
                .param("productId", productId)
                .param("userId", userId)
                .param("rating", content.rating())
                .param("body", content.body())
                .param("now", Timestamp.from(now))
                .query(ReviewPersistenceAdapter::review)
                .optional();
    }

    @Override
    public boolean deleteVisible(UUID userId, UUID productId) {
        return jdbc.sql("delete from reviews where product_id = ? and user_id = ? and hidden_at is null")
                        .params(productId, userId)
                        .update()
                > 0;
    }

    // 이미 숨긴 리뷰를 다시 숨겨도 처음 숨긴 시각과 관리자가 남는다
    @Override
    public Optional<UUID> setHidden(UUID reviewId, boolean hidden, UUID adminId, Instant now) {
        String change = hidden
                ? "hidden_at = coalesce(hidden_at, :now), hidden_by = coalesce(hidden_by, :admin)"
                : "hidden_at = null, hidden_by = null";
        JdbcClient.StatementSpec update = jdbc.sql(
                        "update reviews set " + change + " where id = :id returning product_id")
                .param("id", reviewId);
        return (hidden ? update.param("now", Timestamp.from(now)).param("admin", adminId) : update)
                .query(UUID.class)
                .optional();
    }

    @Override
    public boolean exists(UUID reviewId) {
        return jdbc.sql("select exists (select 1 from reviews where id = ?)")
                .param(reviewId)
                .query(Boolean.class)
                .single();
    }

    @Override
    public boolean saveReply(UUID reviewId, ReviewReply reply, UUID adminId, Instant now) {
        return jdbc.sql("update reviews set reply_body = ?, replied_at = ?, replied_by = ? where id = ? and body <> ''")
                        .params(reply.body(), Timestamp.from(now), adminId, reviewId)
                        .update()
                == 1;
    }

    @Override
    public boolean deleteReply(UUID reviewId) {
        return jdbc.sql("update reviews set reply_body = null, replied_at = null, replied_by = null where id = ?")
                        .param(reviewId)
                        .update()
                == 1;
    }

    private static ReviewResult review(ResultSet rs, int n) throws SQLException {
        return new ReviewResult(
                rs.getObject("id", UUID.class),
                rs.getObject("product_id", UUID.class),
                rs.getObject("user_id", UUID.class),
                rs.getInt("rating"),
                rs.getString("body"),
                rs.getTimestamp("created_at").toInstant(),
                rs.getTimestamp("updated_at").toInstant(),
                rs.getBoolean("hidden"),
                rs.getLong("helpful"),
                reply(rs));
    }

    private static ReviewResult.Reply reply(ResultSet rs) throws SQLException {
        String body = rs.getString("reply_body");
        return body == null
                ? null
                : new ReviewResult.Reply(body, rs.getTimestamp("replied_at").toInstant());
    }
}
