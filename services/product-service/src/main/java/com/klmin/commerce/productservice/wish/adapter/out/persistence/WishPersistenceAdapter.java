package com.klmin.commerce.productservice.wish.adapter.out.persistence;

import com.klmin.commerce.productservice.wish.application.port.out.WishPort;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

@Component
class WishPersistenceAdapter implements WishPort {

    private final JdbcClient jdbc;

    WishPersistenceAdapter(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public List<UUID> findByUser(UUID userId) {
        return jdbc.sql("select product_id from wishes where user_id = ? order by created_at desc, product_id")
                .param(userId)
                .query(UUID.class)
                .list();
    }

    @Override
    public boolean exists(UUID userId, UUID productId) {
        return jdbc.sql("select exists (select 1 from wishes where user_id = ? and product_id = ?)")
                .params(userId, productId)
                .query(Boolean.class)
                .single();
    }

    @Override
    public void insert(UUID userId, UUID productId, Instant now) {
        jdbc.sql("insert into wishes (user_id, product_id, created_at) values (?, ?, ?) on conflict do nothing")
                .params(userId, productId, Timestamp.from(now))
                .update();
    }

    @Override
    public void delete(UUID userId, UUID productId) {
        jdbc.sql("delete from wishes where user_id = ? and product_id = ?")
                .params(userId, productId)
                .update();
    }

    @Override
    public int count(UUID userId) {
        return jdbc.sql("select count(*) from wishes where user_id = ?")
                .param(userId)
                .query(Integer.class)
                .single();
    }
}
