package com.klmin.commerce.outbox;

import org.apache.kafka.clients.producer.ProducerRecord;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.kafka.core.DefaultKafkaProducerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.SendResult;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;
import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 스케줄러 relay 가 같은 키의 메시지를 outbox 에 넣은(커밋된) 순서대로 Kafka 에 넘기는지 확인한다.
 * Kafka 대신 보낸 순서를 기록하는 KafkaTemplate 을 쓴다: 확인할 것은 relay 가 "어떤 행을 언제 보내는가"이고,
 * 파티션 안 순서는 그 뒤 프로듀서(멱등)가 지킨다.
 */
@Testcontainers(disabledWithoutDocker = true)
class SchedulerOutboxRelayIntegrationTest {

    @Container
    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer(DockerImageName.parse("postgres:18-alpine"));

    private static final String TOPIC = "inventory.command";
    private static final String KEY = "order-1";

    private JdbcClient jdbc;
    private TransactionTemplate tx;
    private OutboxWriter writer;
    /** 모든 relay 가 보낸 레코드, 보낸 순서대로 (= 브로커에 도착하는 순서) */
    private final List<ProducerRecord<String, String>> sent = new CopyOnWriteArrayList<>();

    @BeforeEach
    void setUp() {
        var dataSource = new DriverManagerDataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
        jdbc = JdbcClient.create(dataSource);
        tx = new TransactionTemplate(new DataSourceTransactionManager(dataSource));
        // 서비스 Flyway 의 outbox 와 같은 모양 (created_at 기본값 now())
        jdbc.sql("""
                create table if not exists outbox (
                    id            uuid primary key,
                    aggregatetype varchar(100) not null,
                    aggregateid   varchar(100) not null,
                    type          varchar(100) not null,
                    payload       jsonb        not null,
                    created_at    timestamptz  not null default now(),
                    traceparent   varchar(55)
                )""").update();
        jdbc.sql("truncate outbox").update();
        writer = new OutboxWriter(jdbc, new JsonMapper());
        sent.clear();
    }

    @Test
    void 보낸_행은_지우고_헤더에_id_와_type_을_싣는다() {
        var id = tx.execute(status -> writer.append(TOPIC, KEY, "ReserveStock", Map.of("seq", 1)));

        assertThat(relay(record -> { }).relay()).isEqualTo(1);

        assertThat(outboxCount()).isZero();
        assertThat(sent).singleElement().satisfies(record -> {
            assertThat(record.topic()).isEqualTo(TOPIC);
            assertThat(record.key()).isEqualTo(KEY);
            assertThat(header(record, "id")).isEqualTo(id.toString());
            assertThat(header(record, "type")).isEqualTo("ReserveStock");
        });
    }

    @Test
    void 전송이_실패하면_롤백되어_행이_남는다() {
        tx.execute(status -> writer.append(TOPIC, KEY, "ReserveStock", Map.of("seq", 1)));
        var failing = new RecordingKafkaTemplate(sent, record -> { }) {
            @Override
            public CompletableFuture<SendResult<String, String>> send(ProducerRecord<String, String> record) {
                return CompletableFuture.failedFuture(new IllegalStateException("broker down"));
            }
        };
        var relay = new SchedulerOutboxRelay(jdbc, failing, tx, props(100));

        assertThatThrownBy(relay::relay).isInstanceOf(IllegalStateException.class);
        assertThat(outboxCount()).isEqualTo(1);
    }

    /**
     * 인스턴스 A 가 앞 메시지를 보내는 중(느린 전송)에 같은 키의 뒤 메시지가 커밋되면,
     * 인스턴스 B 가 SKIP LOCKED 로 뒤 메시지만 가져가 먼저 보낼 수 있다.
     */
    @Test
    void 인스턴스가_둘이어도_같은_키는_커밋_순서대로_나간다() throws Exception {
        var first = tx.execute(status -> writer.append(TOPIC, KEY, "ReserveStock", Map.of("seq", 1)));

        var aSending = new CountDownLatch(1);
        var aRelease = new CountDownLatch(1);
        var relayA = relay(record -> {        // A 는 전송 중에 멈춘다 (네트워크 지연)
            aSending.countDown();
            await(aRelease);
        });
        var relayB = relay(record -> { });

        var a = CompletableFuture.supplyAsync(relayA::relay);
        assertThat(aSending.await(10, TimeUnit.SECONDS)).isTrue();

        var second = tx.execute(status -> writer.append(TOPIC, KEY, "ReleaseStock", Map.of("seq", 2)));
        assertThat(relayB.relay()).as("A 가 보내는 동안 B 는 보내지 않는다").isZero();

        aRelease.countDown();
        a.get(10, TimeUnit.SECONDS);
        while (outboxCount() > 0) {           // 남은 것은 다음 주기들에 보낸다
            relayB.relay();
        }

        assertThat(sentIds()).containsExactly(first.toString(), second.toString());
    }

    /**
     * 같은 주문을 바꾸는 두 트랜잭션은 주문(Saga) 행 락으로 하나씩 처리된다. 늦게 시작한 트랜잭션이 락을 먼저 잡아
     * 먼저 커밋하면, 그 메시지가 먼저 나가야 한다. created_at 이 트랜잭션 시작 시각(now())이면 거꾸로 나간다.
     */
    @Test
    void 먼저_시작했지만_락을_늦게_잡은_트랜잭션의_메시지는_나중에_나간다() throws Exception {
        var t2Started = new CountDownLatch(1);
        var t1Committed = new CountDownLatch(1);
        // T2: 먼저 시작해 락(여기서는 래치)을 기다린 뒤 쓴다
        var t2 = CompletableFuture.supplyAsync(() -> tx.execute(status -> {
            jdbc.sql("select 1").query().singleValue();   // 트랜잭션 시작 (now() 가 여기서 정해진다)
            t2Started.countDown();
            await(t1Committed);
            return writer.append(TOPIC, KEY, "RefundPoint", Map.of("seq", 2));
        }));
        assertThat(t2Started.await(10, TimeUnit.SECONDS)).isTrue();
        Thread.sleep(20);

        // T1: 나중에 시작했지만 락을 먼저 잡아 먼저 커밋한다
        var first = tx.execute(status -> writer.append(TOPIC, KEY, "ReleaseStock", Map.of("seq", 1)));
        t1Committed.countDown();
        var second = t2.get(10, TimeUnit.SECONDS);

        relay(record -> { }).relay();         // 두 행이 모두 커밋된 뒤 한 번에 읽는다

        assertThat(sentIds()).containsExactly(first.toString(), second.toString());
    }

    @Test
    void 한_트랜잭션에_넣은_같은_키의_메시지는_넣은_순서대로_나간다() {
        var ids = tx.execute(status -> IntStream.range(0, 50)
                .mapToObj(i -> writer.append(TOPIC, KEY, "StockAvailabilityChanged", Map.of("seq", i)).toString())
                .toList());

        relay(record -> { }).relay();

        assertThat(sentIds()).containsExactlyElementsOf(ids);
    }

    private SchedulerOutboxRelay relay(Consumer<ProducerRecord<String, String>> onSend) {
        return new SchedulerOutboxRelay(jdbc, new RecordingKafkaTemplate(sent, onSend), tx, props(100));
    }

    private static OutboxRelayProperties props(int batchSize) {
        return new OutboxRelayProperties(true, Duration.ofMillis(200), batchSize, Duration.ofSeconds(10));
    }

    private List<String> sentIds() {
        return sent.stream().map(record -> header(record, "id")).toList();
    }

    private long outboxCount() {
        return jdbc.sql("select count(*) from outbox").query(Long.class).single();
    }

    private static String header(ProducerRecord<String, String> record, String name) {
        return new String(record.headers().lastHeader(name).value(), StandardCharsets.UTF_8);
    }

    private static void await(CountDownLatch latch) {
        try {
            if (!latch.await(10, TimeUnit.SECONDS)) {
                throw new IllegalStateException("대기 시간 초과");
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }

    /** 브로커 대신 보낸 순서를 기록한다. onSend 는 기록 전에 불려 전송 지연을 흉내 낸다 */
    private static class RecordingKafkaTemplate extends KafkaTemplate<String, String> {

        private final List<ProducerRecord<String, String>> sink;
        private final Consumer<ProducerRecord<String, String>> onSend;

        RecordingKafkaTemplate(List<ProducerRecord<String, String>> sink, Consumer<ProducerRecord<String, String>> onSend) {
            super(new DefaultKafkaProducerFactory<>(Map.of()));
            this.sink = sink;
            this.onSend = onSend;
        }

        @Override
        public CompletableFuture<SendResult<String, String>> send(ProducerRecord<String, String> record) {
            onSend.accept(record);
            sink.add(record);
            return CompletableFuture.completedFuture(new SendResult<>(record, null));
        }
    }
}
