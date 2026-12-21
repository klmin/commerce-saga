package com.klmin.commerce.orderservice;

import com.klmin.commerce.orderservice.order.application.port.in.StuckSagaResult;
import com.klmin.commerce.orderservice.order.application.port.out.OrderSagaPort;
import com.klmin.commerce.orderservice.order.application.port.out.SaveOrderPort;
import com.klmin.commerce.orderservice.order.domain.Order;
import com.klmin.commerce.orderservice.order.domain.OrderLine;
import com.klmin.commerce.orderservice.order.domain.OrderSaga;
import com.klmin.commerce.orderservice.order.domain.Points;
import com.klmin.commerce.orderservice.order.domain.SagaEventType;
import com.klmin.commerce.orderservice.order.domain.SagaState;
import com.klmin.commerce.orderservice.order.domain.UserId;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.support.TransactionTemplate;

import javax.sql.DataSource;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static com.klmin.commerce.orderservice.TestProductIds.pid;
import static com.klmin.commerce.orderservice.TestUserIds.uid;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * 결제 인증 대기의 영속성 (ADR 0043, V13): 결제 인증 키·받은 시각이 저장되고 다시 읽혀 Pay 재전송에 쓰이는지,
 * 멈춘 Saga 스캔이 결제 인증 대기만 awaitingPayment 기준으로 따로 거르는지.
 * 다른 테스트의 행과 섞이지 않게 아주 이른 시각을 쓰고, 멈춘 Saga 스케줄러가 그 행을 먼저 처리하지 않게 끈다
 */
@SpringBootTest(properties = "saga.timeout.enabled=false")
@Import({TestcontainersConfiguration.class, StubProductCatalogConfiguration.class})
@org.testcontainers.junit.jupiter.Testcontainers(disabledWithoutDocker = true)
class AwaitingPaymentPersistenceIntegrationTest {

    private static final Instant BASE = Instant.parse("2001-01-01T00:00:00Z");

    @Autowired
    SaveOrderPort saveOrderPort;

    @Autowired
    OrderSagaPort sagaPort;

    @Autowired
    TransactionTemplate tx;

    @Autowired
    DataSource dataSource;

    /** 결제 2,000 을 기다리는 Saga 를 {@code awaitingSince} 에 대기 시작한 것으로 저장한다 */
    private OrderSaga insertAwaiting(Instant awaitingSince) {
        OrderSaga saga = start(awaitingSince);
        saga.handle(SagaEventType.STOCK_RESERVED, null, awaitingSince);
        assertThat(saga.state()).isEqualTo(SagaState.AWAITING_PAYMENT);
        tx.executeWithoutResult(s -> sagaPort.insert(saga));
        return saga;
    }

    private OrderSaga insertReservingStock(Instant at) {
        OrderSaga saga = start(at);
        tx.executeWithoutResult(s -> sagaPort.insert(saga));
        return saga;
    }

    private OrderSaga start(Instant at) {
        Order order = Order.place(UUID.randomUUID(), UserId.of(uid(41)), List.of(OrderLine.of(pid(10), 2, 1_000L)),
                Points.ZERO, at);
        tx.executeWithoutResult(s -> saveOrderPort.insert(order));
        return OrderSaga.start(order, at);
    }

    @Test
    void paymentKey_andSubmittedAt_roundTrip_andResendUsesStoredKey() {
        OrderSaga inserted = insertAwaiting(BASE);
        Instant submittedAt = BASE.plusSeconds(30);

        tx.executeWithoutResult(s -> {
            OrderSaga saga = sagaPort.findByOrderIdForUpdate(inserted.orderId()).orElseThrow();
            assertThat(saga.state()).isEqualTo(SagaState.AWAITING_PAYMENT);
            assertThat(saga.paymentKey()).isNull();
            saga.submitPayment("pk-round-trip", saga.paidAmount(), submittedAt);
            sagaPort.update(saga);
        });

        // 진행 기록은 지연 로딩이라 트랜잭션 안에서 읽는다(서비스도 트랜잭션 안에서 읽는다)
        OrderSaga loaded = tx.execute(s -> sagaPort.findByOrderId(inserted.orderId()).orElseThrow());
        assertThat(loaded.state()).isEqualTo(SagaState.PAYING);
        assertThat(loaded.paymentKey()).isEqualTo("pk-round-trip");
        assertThat(loaded.awaitingPaymentEndedAt()).contains(submittedAt);
        assertThat(loaded.history()).extracting(h -> h.event()).endsWith(OrderSaga.PAYMENT_SUBMITTED);

        Map<String, Object> row = JdbcClient.create(dataSource)
                .sql("select payment_key, awaiting_payment_ended_at from order_sagas where order_id = ?")
                .param(inserted.orderId())
                .query().singleRow();
        assertThat(row.get("payment_key")).isEqualTo("pk-round-trip");
        assertThat(toInstant(row.get("awaiting_payment_ended_at"))).isEqualTo(submittedAt);

        // 다시 읽은 Saga 의 결제 재전송에도 같은 키가 실린다
        assertThat(loaded.onTimeout(submittedAt.plus(Duration.ofMinutes(1)),
                new com.klmin.commerce.orderservice.order.domain.SagaTimeoutPolicy(Duration.ofSeconds(30), 3, 3)))
                .isEqualTo(new com.klmin.commerce.orderservice.order.domain.SagaAction.Pay(loaded.paidAmount(),
                        "pk-round-trip"));
    }

    @Test
    void findStuckSagas_usesAwaitingPaymentCutoffOnlyForAwaitingPayment() {
        Instant now = BASE.plus(Duration.ofDays(1));
        OrderSaga stuckStep = insertReservingStock(now.minusSeconds(60));
        OrderSaga recentlyAwaiting = insertAwaiting(now.minusSeconds(60));
        OrderSaga expiredAwaiting = insertAwaiting(now.minus(Duration.ofMinutes(20)));

        List<UUID> found = sagaPort.findStuckSagas(now.minusSeconds(30), now.minus(Duration.ofMinutes(10)), 1_000)
                .stream().map(StuckSagaResult::orderId).toList();

        assertThat(found).contains(stuckStep.orderId(), expiredAwaiting.orderId())
                .doesNotContain(recentlyAwaiting.orderId());
        // 오래 멈춘 순
        assertThat(found.indexOf(expiredAwaiting.orderId())).isLessThan(found.indexOf(stuckStep.orderId()));
    }

    private static Instant toInstant(Object value) {
        return switch (value) {
            case java.sql.Timestamp t -> t.toInstant();
            case OffsetDateTime o -> o.toInstant();
            case Instant i -> i;
            default -> throw new IllegalArgumentException("unexpected type: " + value.getClass());
        };
    }
}
