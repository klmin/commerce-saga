package com.klmin.commerce.orderservice.order.adapter.out.persistence;

import static com.klmin.commerce.orderservice.TestProductIds.pid;
import static com.klmin.commerce.orderservice.TestUserIds.uid;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import com.klmin.commerce.orderservice.order.application.port.in.SalesResult;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

/** 매출 장부 뷰(V15)와 통계 쿼리 (ADR 0049) */
@Testcontainers(disabledWithoutDocker = true)
class SalesPersistenceAdapterTest {

    @Container
    static final PostgreSQLContainer postgres = new PostgreSQLContainer(DockerImageName.parse("postgres:18-alpine"));

    private static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");
    // 한국 시간 12월 24일 23:59, 12월 25일 0:00
    private static final Instant DAY24 = Instant.parse("2026-12-24T14:59:00Z");
    private static final Instant DAY25 = Instant.parse("2026-12-24T15:00:00Z");

    private JdbcClient jdbc;
    private SalesPersistenceAdapter adapter;

    @BeforeEach
    void setUp() {
        DriverManagerDataSource dataSource =
                new DriverManagerDataSource(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword());
        Flyway.configure()
                .dataSource(dataSource)
                .locations("classpath:db/migration")
                .cleanDisabled(false)
                .load()
                .clean();
        Flyway.configure()
                .dataSource(dataSource)
                .locations("classpath:db/migration")
                .load()
                .migrate();
        jdbc = JdbcClient.create(dataSource);
        adapter = new SalesPersistenceAdapter(jdbc);
    }

    @Test
    void empty_isZero() {
        assertThat(adapter.total()).isEqualTo(SalesResult.NONE);
        assertThat(adapter.days(Instant.EPOCH, SEOUL)).isEmpty();
        assertThat(adapter.customers(Instant.EPOCH, 0, 10)).isEmpty();
    }

    @Test
    void 완료된_주문만_완료한_날의_결제_금액으로_센다() {
        order(uid(1), DAY24, 0, 0, new Line(pid(1), 2, 1_000, 0));
        order(uid(1), DAY25, 0, 500, new Line(pid(1), 1, 1_000, 0));
        order(uid(2), null, 0, 0, new Line(pid(1), 5, 9_000, 0));

        assertThat(adapter.total()).isEqualTo(new SalesResult(2, 2_500, 0));
        assertThat(adapter.days(Instant.EPOCH, SEOUL))
                .containsExactlyInAnyOrder(
                        new SalesResult.Day(LocalDate.of(2026, 12, 24), 1, new SalesResult(1, 2_000, 0)),
                        new SalesResult.Day(LocalDate.of(2026, 12, 25), 1, new SalesResult(1, 500, 0)));
        assertThat(adapter.days(DAY25, SEOUL)).hasSize(1);
    }

    @Test
    void 구매자는_그날_산_회원_수라_한_회원이_여러_번_사도_한_명이다() {
        order(uid(1), DAY24, 0, 0, new Line(pid(1), 1, 1_000, 0), new Line(pid(2), 1, 1_000, 0));
        order(uid(1), DAY24, 0, 0, new Line(pid(1), 1, 1_000, 0));
        order(uid(2), DAY24, 0, 0, new Line(pid(1), 1, 1_000, 0));
        order(uid(1), DAY25, 0, 0, new Line(pid(1), 1, 1_000, 0));

        assertThat(adapter.days(Instant.EPOCH, SEOUL))
                .extracting(SalesResult.Day::buyers, day -> day.sales().orders())
                .containsExactlyInAnyOrder(tuple(2L, 3L), tuple(1L, 1L));
    }

    @Test
    void 쿠폰은_줄의_몫대로_포인트는_비율로_나누고_합은_결제_금액과_같다() {
        // 총액 10,000 - 쿠폰 1,000 - 포인트 1,000 = 결제 8,000. 줄(쿠폰 뺀 값): 2,700·2,700·3,600
        order(
                uid(1),
                DAY24,
                1_000,
                1_000,
                new Line(pid(1), 1, 3_000, 300),
                new Line(pid(2), 3, 1_000, 300),
                new Line(pid(3), 1, 4_000, 400));

        List<SalesResult.Product> products = adapter.products(Instant.EPOCH, 0, 10);

        assertThat(products)
                .containsExactly(
                        new SalesResult.Product(pid(3), 1, 0, 3_200, 0),
                        new SalesResult.Product(pid(1), 1, 0, 2_400, 0),
                        new SalesResult.Product(pid(2), 3, 0, 2_400, 0));
        assertThat(adapter.total()).isEqualTo(new SalesResult(1, 8_000, 0));
    }

    @Test
    void 나누어떨어지지_않아도_물품별_합이_총_매출과_같다() {
        order(
                uid(1),
                DAY24,
                0,
                1_000,
                new Line(pid(1), 1, 3_333, 0),
                new Line(pid(2), 1, 3_333, 0),
                new Line(pid(3), 1, 3_335, 0));

        assertThat(adapter.products(Instant.EPOCH, 0, 10).stream()
                        .mapToLong(SalesResult.Product::paid)
                        .sum())
                .isEqualTo(adapter.total().paid())
                .isEqualTo(9_001);
    }

    @Test
    void 전액_포인트로_산_주문은_매출_0원인_주문이다() {
        order(uid(1), DAY24, 0, 1_000, new Line(pid(1), 1, 1_000, 0));

        assertThat(adapter.total()).isEqualTo(new SalesResult(1, 0, 0));
    }

    @Test
    void 전액_쿠폰이면_나눌_금액이_0_이어도_센다() {
        order(uid(1), DAY24, 1_000, 0, new Line(pid(1), 1, 1_000, 1_000));

        assertThat(adapter.total()).isEqualTo(new SalesResult(1, 0, 0));
    }

    @Test
    void 환불은_취소가_끝난_날에서_빼고_진행_중인_취소는_빼지_않는다() {
        UUID order = order(
                uid(1),
                DAY24,
                0,
                0,
                new Line(pid(1), 2, 1_000, 0),
                new Line(pid(2), 1, 3_000, 0),
                new Line(pid(3), 1, 500, 0));
        cancel(order, DAY25, 2_000, pid(1));
        cancel(order, null, 500, pid(3));

        assertThat(adapter.total()).isEqualTo(new SalesResult(1, 5_500, 2_000));
        assertThat(adapter.days(Instant.EPOCH, SEOUL))
                .containsExactlyInAnyOrder(
                        new SalesResult.Day(LocalDate.of(2026, 12, 24), 1, new SalesResult(1, 5_500, 0)),
                        new SalesResult.Day(LocalDate.of(2026, 12, 25), 0, new SalesResult(0, 0, 2_000)));
        assertThat(adapter.products(Instant.EPOCH, 0, 10))
                .containsExactly(
                        new SalesResult.Product(pid(2), 1, 0, 3_000, 0),
                        new SalesResult.Product(pid(3), 1, 0, 500, 0),
                        new SalesResult.Product(pid(1), 2, 2, 2_000, 2_000));
    }

    @Test
    void 여러_줄을_한_번에_취소해도_물품별_환불의_합이_환불_금액과_같다() {
        UUID order = order(
                uid(1),
                DAY24,
                0,
                1_000,
                new Line(pid(1), 1, 3_333, 0),
                new Line(pid(2), 1, 3_333, 0),
                new Line(pid(3), 1, 3_335, 0));
        cancel(order, DAY25, 6_001, pid(1), pid(3));

        assertThat(adapter.products(Instant.EPOCH, 0, 10))
                .extracting(SalesResult.Product::refunded)
                .containsExactlyInAnyOrder(0L, 2_999L, 3_002L);
        assertThat(adapter.total()).isEqualTo(new SalesResult(1, 9_001, 6_001));
    }

    @Test
    void 회원별은_순매출_순서이고_기간_밖의_판매는_빠진다() {
        order(uid(1), DAY24, 0, 0, new Line(pid(1), 1, 9_000, 0));
        order(uid(1), DAY25, 0, 0, new Line(pid(1), 1, 1_000, 0));
        order(uid(2), DAY25, 0, 0, new Line(pid(1), 1, 2_000, 0));

        assertThat(adapter.customers(Instant.EPOCH, 0, 10))
                .containsExactly(
                        new SalesResult.Customer(uid(1), new SalesResult(2, 10_000, 0), DAY25),
                        new SalesResult.Customer(uid(2), new SalesResult(1, 2_000, 0), DAY25));
        assertThat(adapter.customers(DAY25, 0, 1))
                .extracting(SalesResult.Customer::userId)
                .containsExactly(uid(2));
        assertThat(adapter.customers(DAY25, 1, 1))
                .extracting(SalesResult.Customer::userId)
                .containsExactly(uid(1));
    }

    @Test
    void 상품_하나의_날짜별_판매와_산_회원() {
        UUID order = order(uid(1), DAY24, 0, 0, new Line(pid(1), 2, 1_000, 0), new Line(pid(2), 1, 7_000, 0));
        cancel(order, DAY25, 2_000, pid(1));
        order(uid(2), DAY25, 0, 0, new Line(pid(1), 3, 1_000, 0));

        assertThat(adapter.productDays(pid(1), Instant.EPOCH, SEOUL))
                .containsExactlyInAnyOrder(
                        new SalesResult.ProductDay(LocalDate.of(2026, 12, 24), 2, 0, 2_000, 0),
                        new SalesResult.ProductDay(LocalDate.of(2026, 12, 25), 3, 2, 3_000, 2_000));
        assertThat(adapter.buyers(pid(1), Instant.EPOCH, 0, 10))
                .containsExactly(
                        new SalesResult.Buyer(uid(2), 3, 0, 3_000, 0, DAY25),
                        new SalesResult.Buyer(uid(1), 2, 2, 2_000, 2_000, DAY24));
    }

    private record Line(UUID productId, int quantity, long unitPrice, long discountShare) {}

    private UUID order(UUID userId, Instant completedAt, long couponDiscount, long point, Line... lines) {
        UUID id = UUID.randomUUID();
        Timestamp created = Timestamp.from(DAY24);
        long total = 0;
        for (Line line : lines) {
            total += line.quantity() * line.unitPrice();
        }
        jdbc.sql("""
                        insert into orders (id, user_id, status, total_amount, point_amount, coupon_discount,
                                            user_coupon_id, completed_at, created_at, updated_at, version)
                        values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 0)""")
                .params(
                        id,
                        userId,
                        completedAt == null ? "PENDING" : "COMPLETED",
                        total,
                        point,
                        couponDiscount,
                        couponDiscount > 0 ? UUID.randomUUID() : null,
                        completedAt == null ? null : Timestamp.from(completedAt),
                        created,
                        created)
                .update();
        for (int i = 0; i < lines.length; i++) {
            jdbc.sql("""
                            insert into order_lines (order_id, line_no, product_id, quantity, unit_price, discount_share)
                            values (?, ?, ?, ?, ?, ?)""")
                    .params(
                            id,
                            i,
                            lines[i].productId(),
                            lines[i].quantity(),
                            lines[i].unitPrice(),
                            lines[i].discountShare())
                    .update();
        }
        return id;
    }

    private void cancel(UUID orderId, Instant completedAt, long refund, UUID... productIds) {
        UUID id = UUID.randomUUID();
        jdbc.sql("""
                        insert into order_cancellations (id, order_id, status, refund_amount, refund_point, created_at,
                                                         completed_at)
                        values (?, ?, ?, ?, 0, ?, ?)""")
                .params(
                        id,
                        orderId,
                        completedAt == null ? "REQUESTED" : "COMPLETED",
                        refund,
                        Timestamp.from(DAY24),
                        completedAt == null ? null : Timestamp.from(completedAt))
                .update();
        jdbc.sql("update order_lines set cancellation_id = ? where order_id = ? and product_id = any(?)")
                .params(id, orderId, productIds)
                .update();
    }
}
