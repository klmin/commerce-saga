package com.klmin.commerce.orderservice;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import com.klmin.commerce.contract.MessageHeaders;
import com.klmin.commerce.contract.Topics;
import com.klmin.commerce.contract.sales.ProductSalesChanged;
import com.klmin.commerce.orderservice.order.application.port.in.AnnounceProductSalesUseCase;
import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.stream.IntStream;
import org.apache.kafka.clients.consumer.Consumer;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.kafka.core.ConsumerFactory;
import org.testcontainers.junit.jupiter.Testcontainers;
import tools.jackson.databind.json.JsonMapper;

/** 최근 판매 수량 변경 → outbox → relay → sales.events (ADR 0064) */
@SpringBootTest(properties = {"management.logging.export.enabled=false", "order.product-sales.enabled=false"})
@Import({TestcontainersConfiguration.class, StubProductCatalogConfiguration.class})
@Testcontainers(disabledWithoutDocker = true)
class ProductSalesEventsIntegrationTest {

    @Autowired
    AnnounceProductSalesUseCase sales;

    @Autowired
    ConsumerFactory<String, String> consumerFactory;

    @Autowired
    JsonMapper json;

    @Autowired
    JdbcClient jdbc;

    private final UUID product = UUID.randomUUID();
    private final UUID other = UUID.randomUUID();
    private final Instant now = Instant.now();
    private final List<ConsumerRecord<String, String>> received = new ArrayList<>();
    private Consumer<String, String> consumer;

    @BeforeEach
    void subscribe() {
        consumer = consumerFactory.createConsumer("test-" + UUID.randomUUID(), "test");
        consumer.subscribe(List.of(Topics.SALES_EVENTS));
    }

    @AfterEach
    void close() {
        consumer.close();
    }

    @Test
    void 최근_30일에_완료된_수량만_세고_끝난_취소는_뺀다() {
        order(daysAgo(1), 2);
        order(daysAgo(29), 3);
        order(daysAgo(31), 100);
        order(null, 100);
        cancel(order(daysAgo(2), 10), now);
        cancel(order(daysAgo(2), 5), null);

        sales.announce();

        assertThat(awaitEvents(1).getFirst())
                .returns(10L, ProductSalesChanged::quantity)
                .returns(1L, ProductSalesChanged::version);
        assertThat(received)
                .allSatisfy(r -> assertThat(new String(
                                r.headers().lastHeader(MessageHeaders.TYPE).value(), StandardCharsets.UTF_8))
                        .isEqualTo(ProductSalesChanged.TYPE));
    }

    @Test
    void 바뀔_때만_다음_version_으로_알리고_기간이_지나면_0_이_된다() {
        order(daysAgo(1), 2);
        sales.announce();
        sales.announce();
        order(daysAgo(1), 1);
        sales.announce();
        jdbc.sql(
                        "update orders set completed_at = ? where id in (select order_id from order_lines where product_id = ?)")
                .params(Timestamp.from(daysAgo(31)), product)
                .update();
        sales.announce();
        sales.announce();

        assertThat(awaitEvents(3))
                .extracting(e -> List.of(e.version(), e.quantity()))
                .containsExactly(List.of(1L, 2L), List.of(2L, 3L), List.of(3L, 0L));
        assertNoMoreThan(3);
    }

    @Test
    void 여러_인스턴스가_겹쳐도_한_번만_알린다() {
        order(daysAgo(1), 4);

        CompletableFuture.allOf(IntStream.range(0, 6)
                        .mapToObj(i -> CompletableFuture.runAsync(sales::announce))
                        .toArray(CompletableFuture[]::new))
                .join();

        assertThat(awaitEvents(1).getFirst().quantity()).isEqualTo(4);
        assertNoMoreThan(1);
    }

    private Instant daysAgo(int days) {
        return now.minus(Duration.ofDays(days));
    }

    /** 다른 상품이 섞인 주문. completedAt 이 없으면 아직 끝나지 않은 주문 */
    private UUID order(Instant completedAt, int quantity) {
        UUID id = UUID.randomUUID();
        Timestamp created = Timestamp.from(now.minus(Duration.ofDays(40)));
        jdbc.sql("""
                        insert into orders (id, user_id, status, total_amount, point_amount, coupon_discount,
                                            completed_at, created_at, updated_at, version)
                        values (?, ?, ?, ?, 0, 0, ?, ?, ?, 0)""")
                .params(
                        id,
                        UUID.randomUUID(),
                        completedAt == null ? "PENDING" : "COMPLETED",
                        1_000L * quantity + 1_000,
                        completedAt == null ? null : Timestamp.from(completedAt),
                        created,
                        created)
                .update();
        line(id, 0, product, quantity);
        line(id, 1, other, 1);
        return id;
    }

    private void line(UUID order, int no, UUID productId, int quantity) {
        jdbc.sql("""
                        insert into order_lines (order_id, line_no, product_id, quantity, unit_price, discount_share)
                        values (?, ?, ?, ?, 1000, 0)""").params(order, no, productId, quantity).update();
    }

    private void cancel(UUID order, Instant completedAt) {
        UUID id = UUID.randomUUID();
        jdbc.sql("""
                        insert into order_cancellations (id, order_id, status, refund_amount, refund_point, created_at,
                                                         completed_at)
                        values (?, ?, ?, 1000, 0, ?, ?)""")
                .params(
                        id,
                        order,
                        completedAt == null ? "REQUESTED" : "COMPLETED",
                        Timestamp.from(now),
                        completedAt == null ? null : Timestamp.from(completedAt))
                .update();
        jdbc.sql("update order_lines set cancellation_id = ? where order_id = ? and product_id = ?")
                .params(id, order, product)
                .update();
    }

    private void poll() {
        consumer.poll(Duration.ofMillis(200)).forEach(r -> {
            if (product.toString().equals(r.key())) {
                received.add(r);
            }
        });
    }

    private List<ProductSalesChanged> awaitEvents(int count) {
        await().atMost(Duration.ofSeconds(30)).until(() -> {
            poll();
            return received.size() >= count;
        });
        return received.stream()
                .map(r -> json.readValue(r.value(), ProductSalesChanged.class))
                .toList();
    }

    private void assertNoMoreThan(int count) {
        long until = System.nanoTime() + Duration.ofSeconds(2).toNanos();
        while (System.nanoTime() < until) {
            poll();
        }
        assertThat(received).hasSize(count);
    }
}
