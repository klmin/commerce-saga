package com.klmin.commerce.notificationservice;

import com.klmin.commerce.contract.MessageHeaders;
import com.klmin.commerce.contract.Topics;
import com.klmin.commerce.contract.inventory.StockAvailabilityChanged;
import com.klmin.commerce.contract.order.OrderCompleted;
import com.klmin.commerce.notificationservice.restock.application.RestockSubscriptionRejectedException;
import com.klmin.commerce.notificationservice.restock.application.port.in.RestockSubscriptionUseCase;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.junit.jupiter.Testcontainers;
import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 재입고 알림 (ADR 0026): 신청 API → inventory.events(살 수 있음) → 신청자마다 알림 한 번 → 알림 목록.
 * 실제 Postgres 에서 V3(부분 유니크·주문 없는 알림)와 상품 행 락으로 신청과 알림 처리가 줄 서는지를 본다
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@Testcontainers(disabledWithoutDocker = true)
class RestockIntegrationTest {

    @Autowired
    KafkaTemplate<String, String> kafkaTemplate;

    @Autowired
    NotificationRepository notifications;

    @Autowired
    RestockSubscriptionUseCase restock;

    @Autowired
    PlatformTransactionManager transactionManager;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    JsonMapper json;

    @Autowired
    MockMvc mvc;

    // 신청 → 재입고 이벤트 → 알림 한 번. 같은 이벤트 재전달·옛 version 은 다시 알리지 않는다. 주문 알림과 섞여도 둘 다 남는다
    @Test
    void restock_notifiesSubscriberOnce_andListsWithProductId() throws Exception {
        UUID user = UUID.randomUUID();
        UUID product = UUID.randomUUID();
        UUID order = UUID.randomUUID();

        mvc.perform(post("/notifications/restock-subscriptions").with(jwt().jwt(j -> j.subject(user.toString())))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"productId\":\"" + product + "\"}"))
                .andExpect(status().isCreated());
        sendStock(product, true, 1);
        sendStock(product, true, 1);
        sendOrderCompleted(order, user);

        await().atMost(Duration.ofSeconds(30)).untilAsserted(() ->
                assertThat(notifications.findByUser(user, null, 10)).hasSize(2));
        sendStock(product, false, 2);
        sendStock(product, true, 1);
        await().during(Duration.ofSeconds(2)).atMost(Duration.ofSeconds(5)).untilAsserted(() ->
                assertThat(notifications.findByUser(user, null, 10)).hasSize(2));

        mvc.perform(get("/notifications/me").with(jwt().jwt(j -> j.subject(user.toString()))))
                .andExpect(jsonPath("$[?(@.type == 'RestockAvailable')].productId").value(product.toString()))
                .andExpect(jsonPath("$[?(@.type == 'OrderCompleted')].orderId").value(order.toString()));
        // 알림을 받은 신청은 끝났다. 지금은 품절(version 2)이라 다시 신청할 수 있다
        mvc.perform(get("/notifications/restock-subscriptions/me").with(jwt().jwt(j -> j.subject(user.toString()))))
                .andExpect(jsonPath("$.length()").value(0));
        assertThat(restock.subscribe(user, product).created()).isTrue();
    }

    // 살 수 있는 상품은 신청을 받지 않는다 (409)
    @Test
    void subscribe_whenInStock_is409() throws Exception {
        UUID user = UUID.randomUUID();
        UUID product = UUID.randomUUID();
        sendStock(product, true, 1);
        await().atMost(Duration.ofSeconds(30)).until(() -> Boolean.TRUE.equals(jdbc.query(
                "select in_stock from product_availability where product_id = ?",
                rs -> rs.next() ? rs.getBoolean(1) : null, product)));

        mvc.perform(post("/notifications/restock-subscriptions").with(jwt().jwt(j -> j.subject(user.toString())))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"productId\":\"" + product + "\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.reason").value("ALREADY_IN_STOCK"));
    }

    /**
     * 신청과 알림 처리는 같은 상품 행 락으로 줄 선다. 알림 처리(여기서는 행을 잠그고 살 수 있음으로 바꾸는 트랜잭션)가
     * 커밋하기 전에 들어온 신청은 기다렸다가, 커밋된 "살 수 있음"을 보고 거절된다. 알림도 못 받고 남는 신청이 없다
     */
    @Test
    void subscribeWaitsForInFlightRestock_thenSeesInStock() throws Exception {
        UUID user = UUID.randomUUID();
        UUID product = UUID.randomUUID();
        jdbc.update("insert into product_availability (product_id, in_stock, version, updated_at) values (?, false, 1, ?)",
                product, java.sql.Timestamp.from(Instant.now()));
        TransactionTemplate tx = new TransactionTemplate(transactionManager);
        CountDownLatch locked = new CountDownLatch(1);
        CountDownLatch finish = new CountDownLatch(1);
        CompletableFuture<Void> restockTx = CompletableFuture.runAsync(() -> tx.executeWithoutResult(s -> {
            jdbc.queryForObject("select version from product_availability where product_id = ? for update",
                    Long.class, product);
            jdbc.update("update product_availability set in_stock = true, version = 2 where product_id = ?", product);
            locked.countDown();
            awaitLatch(finish);
        }));
        CompletableFuture<Void> subscribe = null;
        try {
            assertThat(locked.await(30, TimeUnit.SECONDS)).isTrue();
            subscribe = CompletableFuture.runAsync(() -> restock.subscribe(user, product));
            Thread.sleep(1_000);
            assertThat(subscribe).as("신청은 상품 행 락을 기다려야 한다").isNotDone();
        } finally {
            finish.countDown();
        }
        restockTx.get(30, TimeUnit.SECONDS);
        CompletableFuture<Void> late = subscribe;
        assertThatThrownBy(() -> late.get(30, TimeUnit.SECONDS))
                .hasCauseInstanceOf(RestockSubscriptionRejectedException.class);
        assertThat(restock.mySubscriptions(user)).isEmpty();
    }

    // 같은 사용자의 동시 신청도 하나만 남는다 (상품 행 락 + 부분 유니크)
    @Test
    void concurrentSubscribes_leaveOneActive() throws Exception {
        UUID user = UUID.randomUUID();
        UUID product = UUID.randomUUID();
        CountDownLatch start = new CountDownLatch(1);
        CompletableFuture<?>[] tasks = new CompletableFuture<?>[6];
        for (int i = 0; i < tasks.length; i++) {
            tasks[i] = CompletableFuture.runAsync(() -> {
                awaitLatch(start);
                restock.subscribe(user, product);
            });
        }
        start.countDown();
        CompletableFuture.allOf(tasks).get(30, TimeUnit.SECONDS);

        assertThat(restock.mySubscriptions(user)).hasSize(1);
    }

    // 상한 바로 아래에서 서로 다른 상품에 동시에 신청해도 상한을 넘지 않는다 (사용자 단위 락으로 개수 검사·추가를 줄 세움)
    @Test
    void concurrentSubscribesAtLimit_neverExceedLimit() throws Exception {
        UUID user = UUID.randomUUID();
        int limit = com.klmin.commerce.notificationservice.restock.domain.RestockSubscription.MAX_ACTIVE_PER_USER;
        for (int i = 0; i < limit - 1; i++) {
            restock.subscribe(user, UUID.randomUUID());
        }
        CountDownLatch start = new CountDownLatch(1);
        CompletableFuture<?>[] tasks = new CompletableFuture<?>[4];
        for (int i = 0; i < tasks.length; i++) {
            UUID product = UUID.randomUUID();
            tasks[i] = CompletableFuture.runAsync(() -> {
                awaitLatch(start);
                try {
                    restock.subscribe(user, product);
                } catch (RestockSubscriptionRejectedException tooMany) {
                    // 상한
                }
            });
        }
        start.countDown();
        CompletableFuture.allOf(tasks).get(30, TimeUnit.SECONDS);

        assertThat(restock.mySubscriptions(user)).hasSize(limit);
    }

    private void sendStock(UUID product, boolean inStock, long version) {
        String value = json.writeValueAsString(new StockAvailabilityChanged(product, inStock, version, Instant.now()));
        ProducerRecord<String, String> record = new ProducerRecord<>(Topics.INVENTORY_EVENTS, product.toString(), value);
        record.headers().add(MessageHeaders.ID, UUID.randomUUID().toString().getBytes(StandardCharsets.UTF_8));
        record.headers().add(MessageHeaders.TYPE, StockAvailabilityChanged.TYPE.getBytes(StandardCharsets.UTF_8));
        kafkaTemplate.send(record).join();
    }

    private void sendOrderCompleted(UUID order, UUID user) {
        String value = json.writeValueAsString(new OrderCompleted(order, user, 1000L, 0L, 1000L));
        ProducerRecord<String, String> record = new ProducerRecord<>(Topics.ORDER_EVENTS, order.toString(), value);
        record.headers().add(MessageHeaders.ID, UUID.randomUUID().toString().getBytes(StandardCharsets.UTF_8));
        record.headers().add(MessageHeaders.TYPE, OrderCompleted.TYPE.getBytes(StandardCharsets.UTF_8));
        kafkaTemplate.send(record).join();
    }

    private static void awaitLatch(CountDownLatch latch) {
        try {
            latch.await();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }
}
