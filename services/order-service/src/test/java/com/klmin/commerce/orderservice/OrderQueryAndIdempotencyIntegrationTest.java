package com.klmin.commerce.orderservice;

import com.klmin.commerce.orderservice.order.application.IdempotencyKeyReusedException;
import com.klmin.commerce.orderservice.order.application.port.in.ListMyOrdersQuery;
import com.klmin.commerce.orderservice.order.application.port.in.ListMyOrdersUseCase;
import com.klmin.commerce.orderservice.order.application.port.in.OrderSummaryResult;
import com.klmin.commerce.orderservice.order.application.port.in.PlaceOrderCommand;
import com.klmin.commerce.orderservice.order.application.port.in.PlaceOrderResult;
import com.klmin.commerce.orderservice.order.application.port.in.PlaceOrderUseCase;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static com.klmin.commerce.orderservice.TestProductIds.pid;
import static com.klmin.commerce.orderservice.TestUserIds.uid;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

/**
 * 주문 Idempotency-Key (시나리오 10) 와 내 주문 목록을 실제 Postgres 로 확인한다.
 * 컨텍스트를 테스트끼리 공유하므로 테스트마다 다른 사용자 id 를 쓴다.
 */
@SpringBootTest
@Import({TestcontainersConfiguration.class, StubProductCatalogConfiguration.class})
@Testcontainers(disabledWithoutDocker = true)
class OrderQueryAndIdempotencyIntegrationTest {

    @Autowired
    PlaceOrderUseCase placeOrderUseCase;

    @Autowired
    ListMyOrdersUseCase listMyOrdersUseCase;

    @Autowired
    JdbcClient jdbc;

    private static PlaceOrderCommand command(UUID userId, int quantity, String key) {
        return new PlaceOrderCommand(userId, List.of(new PlaceOrderCommand.Line(pid(10), quantity, 1_000L)), 0L, key);
    }

    private long count(String table, UUID userId) {
        return jdbc.sql("select count(*) from " + table + " where user_id = ?").param(userId).query(Long.class).single();
    }

    @Test
    void sameKeyAtTheSameTime_createsOneOrder_andEveryoneGetsIt() throws Exception {
        UUID userId = uid(41);
        int threads = 8;
        CountDownLatch start = new CountDownLatch(1);
        List<Future<PlaceOrderResult>> results;
        try (ExecutorService pool = Executors.newFixedThreadPool(threads)) {
            results = java.util.stream.IntStream.range(0, threads)
                    .mapToObj(i -> pool.submit(() -> {
                        start.await();
                        return placeOrderUseCase.placeOrder(command(userId, 1, "double-click"));
                    }))
                    .toList();
            start.countDown();
        }

        List<PlaceOrderResult> done = results.stream().map(f -> {
            try {
                return f.get();
            } catch (Exception e) {
                throw new AssertionError(e);
            }
        }).toList();
        assertThat(done).filteredOn(PlaceOrderResult::created).hasSize(1);
        assertThat(done).extracting(r -> r.order().id()).containsOnly(done.getFirst().order().id());
        assertThat(count("orders", userId)).isEqualTo(1);
        assertThat(count("order_sagas", userId)).isEqualTo(1);
        assertThat(count("order_idempotency_keys", userId)).isEqualTo(1);
    }

    @Test
    void sameKeyDifferentBody_isRejected_andRollsBackNothingOfTheFirst() {
        UUID userId = uid(42);
        PlaceOrderResult first = placeOrderUseCase.placeOrder(command(userId, 1, "k"));

        assertThatThrownBy(() -> placeOrderUseCase.placeOrder(command(userId, 2, "k")))
                .isInstanceOf(IdempotencyKeyReusedException.class);
        assertThat(count("orders", userId)).isEqualTo(1);
        assertThat(placeOrderUseCase.placeOrder(command(userId, 1, "k")).order().id()).isEqualTo(first.order().id());
    }

    @Test
    void myOrders_newestFirst_withCursor_onlyMine() {
        UUID userId = uid(43);
        UUID first = placeOrderUseCase.placeOrder(command(userId, 1, null)).order().id();
        UUID second = placeOrderUseCase.placeOrder(command(userId, 2, null)).order().id();
        UUID third = placeOrderUseCase.placeOrder(command(userId, 3, null)).order().id();
        placeOrderUseCase.placeOrder(command(uid(44), 1, null));

        List<OrderSummaryResult> page1 = listMyOrdersUseCase.listMyOrders(new ListMyOrdersQuery(userId, null, 2));
        List<OrderSummaryResult> page2 = listMyOrdersUseCase.listMyOrders(
                new ListMyOrdersQuery(userId, page1.getLast().orderId(), 2));

        assertThat(page1).extracting(OrderSummaryResult::orderId).containsExactly(third, second);
        assertThat(page2).extracting(OrderSummaryResult::orderId).containsExactly(first);
        assertThat(page1.getFirst().lines()).containsExactly(new OrderSummaryResult.Line(pid(10), 3, 1_000L));
        assertThat(page1.getFirst().totalAmount()).isEqualTo(3_000L);
        assertThat(page1.getFirst().status()).isNotBlank();
        assertThat(listMyOrdersUseCase.listMyOrders(new ListMyOrdersQuery(uid(45), null, 20))).isEmpty();
    }

    /** 결제를 기다리는 주문만 구분한다 (ADR 0043) */
    @Test
    void myOrders_marksOnlyOrdersAwaitingPayment() {
        UUID userId = uid(46);
        UUID awaiting = placeOrderUseCase.placeOrder(command(userId, 1, null)).order().id();
        UUID reserving = placeOrderUseCase.placeOrder(command(userId, 1, null)).order().id();
        jdbc.sql("update order_sagas set state = 'AWAITING_PAYMENT' where order_id = :id").param("id", awaiting).update();

        assertThat(listMyOrdersUseCase.listMyOrders(new ListMyOrdersQuery(userId, null, 20)))
                .extracting(OrderSummaryResult::orderId, OrderSummaryResult::awaitingPayment)
                .containsExactly(tuple(reserving, false), tuple(awaiting, true));
    }
}
