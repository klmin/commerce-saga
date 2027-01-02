package com.klmin.commerce.notificationservice;

import com.github.f4b6a3.uuid.UuidCreator;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import javax.sql.DataSource;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class NotificationRepository {

    static final int MAX_PAGE_SIZE = 50;

    private final JdbcClient jdbc;

    NotificationRepository(DataSource dataSource) {
        this.jdbc = JdbcClient.create(dataSource);
    }

    /**
     * id 는 저장 전에 UUIDv7 로 만든다 (ADR 0018). 시간순이라 id 순 = 최신순이고, 커서 페이징이 id 로 그대로 된다.
     *
     * @return 새로 만들었으면 true, 같은 주문·종류의 알림이 이미 있으면 false (중복 이벤트)
     */
    boolean insertIfAbsent(UUID orderId, UUID userId, String type, String message) {
        return insertIfAbsent(orderId, userId, type, null, message);
    }

    /**
     * 취소 건마다 하나인 알림 (부분 취소, ADR 0024). 유니크는 (order_id, type, cancellation_id), null 끼리도 같은 값으로 본다.
     *
     * @return 새로 만들었으면 true, 같은 주문·종류·취소 건의 알림이 이미 있으면 false (중복 이벤트)
     */
    boolean insertIfAbsent(UUID orderId, UUID userId, String type, UUID cancellationId, String message) {
        return jdbc.sql("""
                        insert into notifications (id, order_id, user_id, type, cancellation_id, message)
                        values (?, ?, ?, ?, cast(? as uuid), ?)
                        on conflict (order_id, type, cancellation_id) where order_id is not null do nothing
                        """)
                        .params(UuidCreator.getTimeOrderedEpoch(), orderId, userId, type, cancellationId, message)
                        .update()
                == 1;
    }

    /** 최신순. beforeId 가 있으면 그보다 오래된 것 (커서 페이징) */
    List<Notification> findByUser(UUID userId, UUID beforeId, int size) {
        return jdbc.sql("""
                        select id, order_id, type, message, created_at, product_id, read_at
                        from notifications
                        where user_id = :userId and (:beforeId::uuid is null or id < :beforeId::uuid)
                        order by id desc
                        limit :size
                        """)
                .param("userId", userId)
                .param("beforeId", beforeId)
                .param("size", Math.min(size, MAX_PAGE_SIZE))
                .query(Notification.class)
                .list();
    }

    long countUnread(UUID userId) {
        return jdbc.sql("select count(*) from notifications where user_id = ? and read_at is null")
                .params(userId)
                .query(Long.class)
                .single();
    }

    /**
     * 내 알림 하나를 읽음으로. 이미 읽었으면 처음 읽은 시각을 그대로 둔다 (멱등)
     *
     * @return 내 알림이 아니거나 없으면 false
     */
    boolean markRead(UUID userId, UUID id, Instant readAt) {
        return jdbc.sql("""
                        update notifications set read_at = coalesce(read_at, :readAt)
                        where id = :id and user_id = :userId
                        """)
                        .param("readAt", Timestamp.from(readAt))
                        .param("id", id)
                        .param("userId", userId)
                        .update()
                == 1;
    }

    /** 내 안 읽은 알림 중 lastId 까지(그것 포함, id 순 = 시간 순)를 읽음으로 */
    void markReadUpTo(UUID userId, UUID lastId, Instant readAt) {
        jdbc.sql("""
                        update notifications set read_at = :readAt
                        where user_id = :userId and id <= :lastId and read_at is null
                        """)
                .param("readAt", Timestamp.from(readAt))
                .param("userId", userId)
                .param("lastId", lastId)
                .update();
    }

    /**
     * @param orderId   주문 알림의 주문. 재입고 알림(ADR 0026)은 null
     * @param productId 재입고 알림의 상품(화면이 이름·상세 링크를 붙인다). 주문 알림은 null
     * @param readAt    읽은 시각. 안 읽었으면 null
     */
    record Notification(
            UUID id, UUID orderId, String type, String message, Instant createdAt, UUID productId, Instant readAt) {

        Notification(UUID id, UUID orderId, String type, String message, Instant createdAt) {
            this(id, orderId, type, message, createdAt, null, null);
        }
    }
}
