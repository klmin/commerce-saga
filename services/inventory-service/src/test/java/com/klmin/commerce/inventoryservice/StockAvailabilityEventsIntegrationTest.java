package com.klmin.commerce.inventoryservice;

import com.klmin.commerce.contract.MessageHeaders;
import com.klmin.commerce.contract.Topics;
import com.klmin.commerce.contract.inventory.StockAvailabilityChanged;
import com.klmin.commerce.inventoryservice.stock.application.port.in.AdjustStockCommand;
import com.klmin.commerce.inventoryservice.stock.application.port.in.AdjustStockUseCase;
import com.klmin.commerce.inventoryservice.stock.application.port.in.AnnounceInitialAvailabilityUseCase;
import com.klmin.commerce.inventoryservice.stock.application.port.in.ReleaseStockUseCase;
import com.klmin.commerce.inventoryservice.stock.application.port.in.ReserveStockCommand;
import com.klmin.commerce.inventoryservice.stock.application.port.in.ReserveStockUseCase;
import org.apache.kafka.clients.consumer.Consumer;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.core.ConsumerFactory;
import org.testcontainers.junit.jupiter.Testcontainers;
import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

/**
 * 재고 "살 수 있음 ↔ 품절" 전환 → outbox → relay → inventory.events (ADR 0025).
 * 실제 Postgres 에서 예약 조건부 UPDATE 의 RETURNING·version 증가와 처음 한 번 알림을 본다.
 */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@Testcontainers(disabledWithoutDocker = true)
class StockAvailabilityEventsIntegrationTest {

    // V2 시드: 재고 0 인 상품
    private static final UUID P5 = UUID.fromString("01900000-0000-7000-8000-000000000005");
    private static final UUID ADMIN = UUID.fromString("01900000-0000-7000-8001-000000000100");

    @Autowired
    ReserveStockUseCase reserveStockUseCase;

    @Autowired
    ReleaseStockUseCase releaseStockUseCase;

    @Autowired
    AdjustStockUseCase adjustStockUseCase;

    @Autowired
    AnnounceInitialAvailabilityUseCase announceUseCase;

    @Autowired
    ConsumerFactory<String, String> consumerFactory;

    @Autowired
    JsonMapper json;

    @Autowired
    JdbcTemplate jdbc;

    private Consumer<String, String> consumer;
    private final List<ConsumerRecord<String, String>> received = new ArrayList<>();

    @BeforeEach
    void subscribe() {
        consumer = consumerFactory.createConsumer("test-" + UUID.randomUUID(), "test");
        consumer.subscribe(List.of(Topics.INVENTORY_EVENTS));
    }

    @AfterEach
    void close() {
        consumer.close();
    }

    // 한 번도 알리지 않았는데 가용이 있는 행(V10 이전 행·시드)은 "살 수 있음" version 1 로 한 번 알린다.
    // 스케줄러와 겹쳐 불러도 SKIP LOCKED·version 조건으로 한 번만 나간다. 품절 시드(P5)는 알리지 않는다(받는 쪽 기본값이 품절)
    @Test
    void unannouncedInStockRows_areAnnouncedOnce() {
        UUID productId = UUID.randomUUID();
        jdbc.update("insert into stocks (product_id, available, reserved, updated_at) values (?, 4, 0, now())",
                productId);

        announceUseCase.announceBatch();
        announceUseCase.announceBatch();

        List<StockAvailabilityChanged> events = awaitEvents(productId, 1);
        assertThat(events.getFirst()).satisfies(e -> {
            assertThat(e.productId()).isEqualTo(productId);
            assertThat(e.inStock()).isTrue();
            assertThat(e.version()).isEqualTo(1);
            assertThat(e.occurredAt()).isNotNull();
        });
        assertThat(version(productId)).isEqualTo(1);
        assertThat(version(P5)).isZero();
        assertNoMoreEvents(productId, 1);
    }

    // 마지막 재고를 잡은 예약만 품절을 알리고, 해제로 다시 살 수 있게 되면 다음 version 으로 알린다
    @Test
    void reserveToZero_thenRelease_publishesSoldOutThenInStock() {
        UUID productId = newStock(2);
        UUID first = UUID.randomUUID();
        reserveStockUseCase.reserve(UUID.randomUUID(), oneUnit(first, productId));
        reserveStockUseCase.reserve(UUID.randomUUID(), oneUnit(UUID.randomUUID(), productId));

        releaseStockUseCase.release(UUID.randomUUID(), first);

        List<StockAvailabilityChanged> events = awaitEvents(productId, 2);
        assertThat(events).extracting(StockAvailabilityChanged::inStock, StockAvailabilityChanged::version)
                .containsExactly(org.assertj.core.groups.Tuple.tuple(false, 2L),
                        org.assertj.core.groups.Tuple.tuple(true, 3L));
        assertThat(version(productId)).isEqualTo(3);
        assertNoMoreEvents(productId, 2);
    }

    // 마지막 몇 개를 여럿이 동시에 노려도 0 으로 만든 예약 하나만 품절을 알린다 (version 은 행 락 안에서 오른다)
    @Test
    void concurrentReservations_publishSoldOutExactlyOnce() throws Exception {
        UUID productId = newStock(3);
        CountDownLatch start = new CountDownLatch(1);
        List<CompletableFuture<Void>> tasks = new ArrayList<>();
        for (int i = 0; i < 8; i++) {
            tasks.add(CompletableFuture.runAsync(() -> {
                awaitLatch(start);
                try {
                    reserveStockUseCase.reserve(UUID.randomUUID(), oneUnit(UUID.randomUUID(), productId));
                } catch (RuntimeException raceLost) {
                    // 확인과 차감 사이에 다른 예약이 가져감: 통째로 롤백 (리스너라면 다시 받아 거절한다)
                }
            }));
        }
        start.countDown();
        CompletableFuture.allOf(tasks.toArray(CompletableFuture[]::new)).get(60, TimeUnit.SECONDS);

        assertThat(jdbc.queryForObject("select available from stocks where product_id = ?", Long.class, productId))
                .isZero();
        assertThat(awaitEvents(productId, 1)).extracting(StockAvailabilityChanged::inStock,
                        StockAvailabilityChanged::version)
                .containsExactly(org.assertj.core.groups.Tuple.tuple(false, 2L));
        assertThat(version(productId)).isEqualTo(2);
        assertNoMoreEvents(productId, 1);
    }

    // 관리자가 새 상품에 처음 입고하면 살 수 있음 version 1. 메시지 키는 상품 id
    @Test
    void firstInbound_publishesInStock_keyedByProductId() {
        UUID productId = UUID.randomUUID();

        adjustStockUseCase.adjust(new AdjustStockCommand(productId, 5, "첫 입고", ADMIN, UUID.randomUUID().toString()));

        ConsumerRecord<String, String> record = awaitRecords(productId, 1).getFirst();
        assertThat(record.key()).isEqualTo(productId.toString());
        assertThat(header(record, MessageHeaders.TYPE)).isEqualTo(StockAvailabilityChanged.TYPE);
        assertThat(header(record, MessageHeaders.ID)).isNotBlank();
        StockAvailabilityChanged event = json.readValue(record.value(), StockAvailabilityChanged.class);
        assertThat(event.inStock()).isTrue();
        assertThat(event.version()).isEqualTo(1);
    }

    /** 이미 "살 수 있음" version 1 로 알린 재고 (처음 알림 스케줄러가 건드리지 않게) */
    private UUID newStock(int available) {
        UUID productId = UUID.randomUUID();
        jdbc.update("insert into stocks (product_id, available, reserved, updated_at, availability_version) "
                + "values (?, ?, 0, now(), 1)", productId, available);
        return productId;
    }

    private long version(UUID productId) {
        return jdbc.queryForObject("select availability_version from stocks where product_id = ?", Long.class,
                productId);
    }

    private static ReserveStockCommand oneUnit(UUID orderId, UUID productId) {
        return new ReserveStockCommand(orderId, List.of(new ReserveStockCommand.Line(productId, 1)));
    }

    private List<StockAvailabilityChanged> awaitEvents(UUID productId, int count) {
        return awaitRecords(productId, count).stream()
                .map(r -> json.readValue(r.value(), StockAvailabilityChanged.class))
                .toList();
    }

    private List<ConsumerRecord<String, String>> awaitRecords(UUID productId, int count) {
        await().atMost(Duration.ofSeconds(30)).until(() -> {
            consumer.poll(Duration.ofMillis(200)).forEach(received::add);
            return received.stream().filter(r -> productId.toString().equals(r.key())).count() >= count;
        });
        return received.stream().filter(r -> productId.toString().equals(r.key())).toList();
    }

    /** 잠시 더 기다려도 그 상품의 이벤트가 더 오지 않는다 */
    private void assertNoMoreEvents(UUID productId, int expected) {
        long until = System.currentTimeMillis() + 2_000;
        while (System.currentTimeMillis() < until) {
            consumer.poll(Duration.ofMillis(200)).forEach(received::add);
        }
        assertThat(received.stream().filter(r -> productId.toString().equals(r.key()))).hasSize(expected);
    }

    private static void awaitLatch(CountDownLatch latch) {
        try {
            latch.await();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }

    private static String header(ConsumerRecord<?, ?> record, String name) {
        var header = record.headers().lastHeader(name);
        return header == null ? null : new String(header.value(), StandardCharsets.UTF_8);
    }
}
