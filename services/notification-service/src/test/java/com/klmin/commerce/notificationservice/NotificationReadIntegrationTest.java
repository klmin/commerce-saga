package com.klmin.commerce.notificationservice;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import javax.sql.DataSource;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.testcontainers.junit.jupiter.Testcontainers;

/** 알림 읽음 표시 (ADR 0026 7절) */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@Testcontainers(disabledWithoutDocker = true)
class NotificationReadIntegrationTest {

    private static final Instant FIRST = Instant.parse("2027-01-02T00:00:00Z");

    @Autowired
    NotificationRepository repository;

    @Autowired
    DataSource dataSource;

    @Test
    void markRead_onlyMine_keepsFirstReadTime() {
        UUID me = UUID.randomUUID();
        UUID other = UUID.randomUUID();
        UUID mine = notify(me);
        UUID others = notify(other);

        assertThat(repository.countUnread(me)).isEqualTo(1);
        assertThat(repository.markRead(me, others, FIRST)).isFalse();
        assertThat(repository.markRead(me, mine, FIRST)).isTrue();
        assertThat(repository.markRead(me, mine, FIRST.plusSeconds(60))).isTrue();

        assertThat(repository.findByUser(me, null, 10))
                .extracting(NotificationRepository.Notification::readAt)
                .containsExactly(FIRST);
        assertThat(repository.countUnread(me)).isZero();
        assertThat(repository.countUnread(other)).isEqualTo(1);
    }

    @Test
    void markReadUpTo_leavesLaterAndOthersUnread_keepsFirstReadTime() {
        UUID me = UUID.randomUUID();
        UUID other = UUID.randomUUID();
        UUID oldest = notify(me);
        notify(other);
        UUID lastSeen = notify(me);
        UUID arrivedLater = notify(me);
        repository.markRead(me, oldest, FIRST);

        repository.markReadUpTo(me, lastSeen, FIRST.plusSeconds(60));

        List<NotificationRepository.Notification> found = repository.findByUser(me, null, 10);
        assertThat(found)
                .extracting(NotificationRepository.Notification::id)
                .containsExactly(arrivedLater, lastSeen, oldest);
        assertThat(found)
                .extracting(NotificationRepository.Notification::readAt)
                .containsExactly(null, FIRST.plusSeconds(60), FIRST);
        assertThat(repository.countUnread(other)).isEqualTo(1);
    }

    // 배포 직후 지난 알림이 모두 안 읽음으로 세어지지 않게
    @Test
    void migration_existingAreRead_newAreUnread() {
        String schema = "before_read_at";
        Flyway.configure()
                .dataSource(dataSource)
                .schemas(schema)
                .target("3")
                .load()
                .migrate();
        JdbcClient jdbc = JdbcClient.create(dataSource);
        insertRaw(jdbc, schema);

        Flyway.configure().dataSource(dataSource).schemas(schema).load().migrate();
        insertRaw(jdbc, schema);

        assertThat(jdbc.sql("select read_at is null from " + schema + ".notifications order by created_at")
                        .query(Boolean.class)
                        .list())
                .containsExactly(false, true);
    }

    private static void insertRaw(JdbcClient jdbc, String schema) {
        jdbc.sql("insert into " + schema + ".notifications (id, order_id, user_id, type, message)"
                        + " values (?, ?, ?, 'OrderCompleted', '완료')")
                .params(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID())
                .update();
    }

    private UUID notify(UUID userId) {
        repository.insertIfAbsent(UUID.randomUUID(), userId, "OrderCompleted", "완료");
        return repository.findByUser(userId, null, 1).getFirst().id();
    }
}
