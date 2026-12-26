package com.klmin.commerce.orderservice.review.adapter.out.persistence;

import com.klmin.commerce.orderservice.review.application.port.out.HelpfulPort;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

@Component
class HelpfulPersistenceAdapter implements HelpfulPort {

    private final JdbcClient jdbc;

    HelpfulPersistenceAdapter(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Optional<UUID> lockVisibleAuthor(UUID reviewId) {
        return jdbc.sql("select user_id from reviews where id = ? and body <> '' and hidden_at is null for share")
                .param(reviewId)
                .query(UUID.class)
                .optional();
    }

    @Override
    public void insert(UUID reviewId, UUID userId, Instant now) {
        jdbc.sql("insert into review_helpfuls (review_id, user_id, created_at) values (?, ?, ?) on conflict do nothing")
                .params(reviewId, userId, Timestamp.from(now))
                .update();
    }

    @Override
    public void delete(UUID reviewId, UUID userId) {
        jdbc.sql("delete from review_helpfuls where review_id = ? and user_id = ?")
                .params(reviewId, userId)
                .update();
    }

    @Override
    public List<UUID> findReviewIds(UUID userId, UUID productId) {
        return jdbc.sql("""
                        select h.review_id from review_helpfuls h join reviews r on r.id = h.review_id
                        where h.user_id = ? and r.product_id = ?
                        """).params(userId, productId).query(UUID.class).list();
    }
}
