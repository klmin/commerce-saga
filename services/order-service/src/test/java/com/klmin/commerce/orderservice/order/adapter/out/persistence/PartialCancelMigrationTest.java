package com.klmin.commerce.orderservice.order.adapter.out.persistence;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** V11 (ADR 0024): 이미 완료된 주문은 마지막 변경 시각을 완료 시각으로 채우고, 나머지는 비워 둔다 */
@Testcontainers(disabledWithoutDocker = true)
class PartialCancelMigrationTest {

    @Container
    static final PostgreSQLContainer postgres = new PostgreSQLContainer(DockerImageName.parse("postgres:18-alpine"));

    @Test
    void v11_backfillsCompletedAtOnlyForCompletedOrders() {
        DriverManagerDataSource dataSource =
                new DriverManagerDataSource(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword());
        JdbcClient jdbc = JdbcClient.create(dataSource);
        flyway(dataSource, "10").migrate();

        Instant updatedAt = Instant.parse("2026-11-30T12:00:00Z");
        UUID completed = UUID.randomUUID();
        UUID cancelled = UUID.randomUUID();
        UUID pending = UUID.randomUUID();
        insertOrder(jdbc, completed, "COMPLETED", updatedAt);
        insertOrder(jdbc, cancelled, "CANCELLED", updatedAt);
        insertOrder(jdbc, pending, "PENDING", updatedAt);

        flyway(dataSource, "11").migrate();

        assertThat(completedAt(jdbc, completed)).isEqualTo(updatedAt);
        assertThat(completedAt(jdbc, cancelled)).isNull();
        assertThat(completedAt(jdbc, pending)).isNull();
    }

    private static Flyway flyway(DriverManagerDataSource dataSource, String target) {
        return Flyway.configure().dataSource(dataSource).locations("classpath:db/migration").target(target).load();
    }

    private static void insertOrder(JdbcClient jdbc, UUID id, String status, Instant updatedAt) {
        jdbc.sql("""
                        insert into orders (id, user_id, status, total_amount, point_amount, cancel_reason,
                                            created_at, updated_at, version)
                        values (?, '01900000-0000-7000-8001-000000000001', ?, 1000, 0, null, ?, ?, 0)
                        """)
                .params(id, status, Timestamp.from(updatedAt), Timestamp.from(updatedAt))
                .update();
    }

    private static Instant completedAt(JdbcClient jdbc, UUID id) {
        Timestamp value = jdbc.sql("select completed_at from orders where id = ?").param(id)
                .query((rs, n) -> rs.getTimestamp(1)).list().getFirst();
        return value == null ? null : value.toInstant();
    }
}
