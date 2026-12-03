package com.klmin.commerce.notificationservice.restock.adapter.out.persistence;

import com.github.f4b6a3.uuid.UuidCreator;
import com.klmin.commerce.notificationservice.restock.application.port.out.ProductAvailabilityPort;
import com.klmin.commerce.notificationservice.restock.application.port.out.RestockNotificationPort;
import com.klmin.commerce.notificationservice.restock.application.port.out.RestockSubscriptionPort;
import com.klmin.commerce.notificationservice.restock.domain.ProductAvailability;
import com.klmin.commerce.notificationservice.restock.domain.RestockSubscription;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import javax.sql.DataSource;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** 재입고 알림의 저장소 (V3, ADR 0026). JDBC 로 직접 쓴다(이 서비스는 JPA 를 쓰지 않는다) */
@Component
class RestockPersistenceAdapter implements ProductAvailabilityPort, RestockSubscriptionPort, RestockNotificationPort {

    static final String RESTOCK_TYPE = "RestockAvailable";
    static final String RESTOCK_MESSAGE = "재입고 알림을 신청하신 상품을 다시 구매할 수 있게 되었습니다. 수량이 적으면 금방 품절될 수 있습니다.";

    private static final RowMapper<RestockSubscription> SUBSCRIPTION = (rs, n) -> RestockSubscription.restore(
            rs.getObject("id", UUID.class), rs.getObject("user_id", UUID.class),
            rs.getObject("product_id", UUID.class), RestockSubscription.Status.valueOf(rs.getString("status")),
            rs.getTimestamp("created_at").toInstant());

    private final JdbcClient jdbc;

    RestockPersistenceAdapter(DataSource dataSource) {
        this.jdbc = JdbcClient.create(dataSource);
    }

    // 없으면 품절·version 0 으로 만들고, 있든 없든 그 행을 잠근다. 동시에 두 트랜잭션이 만들려 해도 하나만 들어간다
    @Override
    public ProductAvailability lockOrCreate(UUID productId, Instant now) {
        jdbc.sql("""
                        insert into product_availability (product_id, in_stock, version, updated_at)
                        values (?, false, 0, ?)
                        on conflict (product_id) do nothing
                        """)
                .params(productId, Timestamp.from(now))
                .update();
        return jdbc.sql("select in_stock, version from product_availability where product_id = ? for update")
                .param(productId)
                .query((rs, n) -> ProductAvailability.restore(productId, rs.getBoolean("in_stock"),
                        rs.getLong("version")))
                .single();
    }

    @Override
    public void save(ProductAvailability availability, Instant now) {
        jdbc.sql("update product_availability set in_stock = ?, version = ?, updated_at = ? where product_id = ?")
                .params(availability.inStock(), availability.version(), Timestamp.from(now), availability.productId())
                .update();
    }

    // 트랜잭션 advisory 락: 커밋·롤백 때 풀린다. 키는 사용자 id 의 64비트 요약(드물게 다른 사용자와 겹치면 잠깐 같이 줄 설 뿐)
    @Override
    public void lockUser(UUID userId) {
        jdbc.sql("select pg_advisory_xact_lock(?)")
                .param(userId.getMostSignificantBits() ^ userId.getLeastSignificantBits())
                .query((rs, n) -> 0)
                .single();
    }

    @Override
    public Optional<RestockSubscription> findActive(UUID userId, UUID productId) {
        return jdbc.sql("""
                        select id, user_id, product_id, status, created_at from restock_subscriptions
                        where user_id = ? and product_id = ? and status = 'ACTIVE'
                        """)
                .params(userId, productId)
                .query(SUBSCRIPTION)
                .optional();
    }

    @Override
    public int countActive(UUID userId) {
        return jdbc.sql("select count(*) from restock_subscriptions where user_id = ? and status = 'ACTIVE'")
                .param(userId)
                .query(Integer.class)
                .single();
    }

    @Override
    public void insert(RestockSubscription s) {
        jdbc.sql("""
                        insert into restock_subscriptions (id, user_id, product_id, status, created_at)
                        values (?, ?, ?, ?, ?)
                        """)
                .params(s.id(), s.userId(), s.productId(), s.status().name(), Timestamp.from(s.createdAt()))
                .update();
    }

    @Override
    public boolean cancelActive(UUID userId, UUID productId, Instant now) {
        return jdbc.sql("""
                        update restock_subscriptions set status = 'CANCELLED', cancelled_at = ?
                        where user_id = ? and product_id = ? and status = 'ACTIVE'
                        """)
                .params(Timestamp.from(now), userId, productId)
                .update() == 1;
    }

    @Override
    public List<RestockSubscription> markActiveNotified(UUID productId, Instant now) {
        return jdbc.sql("""
                        update restock_subscriptions set status = 'NOTIFIED', notified_at = ?
                        where product_id = ? and status = 'ACTIVE'
                        returning id, user_id, product_id, status, created_at
                        """)
                .params(Timestamp.from(now), productId)
                .query(SUBSCRIPTION)
                .list();
    }

    @Override
    public List<RestockSubscription> findActiveByUser(UUID userId) {
        return jdbc.sql("""
                        select id, user_id, product_id, status, created_at from restock_subscriptions
                        where user_id = ? and status = 'ACTIVE'
                        order by id desc
                        """)
                .param(userId)
                .query(SUBSCRIPTION)
                .list();
    }

    // 알림 id 는 UUIDv7 (ADR 0018). 주문이 없는 알림이라 order_id 는 비우고 상품·신청을 남긴다
    @Override
    public boolean notifyRestock(RestockSubscription s) {
        return jdbc.sql("""
                        insert into notifications (id, user_id, type, message, product_id, subscription_id)
                        values (?, ?, ?, ?, ?, ?)
                        on conflict (subscription_id) where subscription_id is not null do nothing
                        """)
                .params(UuidCreator.getTimeOrderedEpoch(), s.userId(), RESTOCK_TYPE, RESTOCK_MESSAGE, s.productId(),
                        s.id())
                .update() == 1;
    }
}
