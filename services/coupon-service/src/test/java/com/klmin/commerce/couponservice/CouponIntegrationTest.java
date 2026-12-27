package com.klmin.commerce.couponservice;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;

import com.klmin.commerce.contract.MessageHeaders;
import com.klmin.commerce.contract.Topics;
import com.klmin.commerce.contract.auth.UserRegistered;
import com.klmin.commerce.contract.coupon.CouponRestored;
import com.klmin.commerce.contract.coupon.CouponUseFailed;
import com.klmin.commerce.contract.coupon.CouponUsed;
import com.klmin.commerce.contract.coupon.RestoreCoupon;
import com.klmin.commerce.contract.coupon.UseCoupon;
import com.klmin.commerce.couponservice.coupon.application.CouponNotClaimableException;
import com.klmin.commerce.couponservice.coupon.application.CouponNotFoundException;
import com.klmin.commerce.couponservice.coupon.application.port.in.AdminCouponResult;
import com.klmin.commerce.couponservice.coupon.application.port.in.ClaimCouponResult;
import com.klmin.commerce.couponservice.coupon.application.port.in.ClaimCouponUseCase;
import com.klmin.commerce.couponservice.coupon.application.port.in.CouponQueryUseCase;
import com.klmin.commerce.couponservice.coupon.application.port.in.CreateCouponCommand;
import com.klmin.commerce.couponservice.coupon.application.port.in.IssueSignupCouponsUseCase;
import com.klmin.commerce.couponservice.coupon.application.port.in.ManageCouponsUseCase;
import com.klmin.commerce.couponservice.coupon.application.port.in.MyCouponResult;
import com.klmin.commerce.couponservice.coupon.application.port.in.UseCouponCommand;
import com.klmin.commerce.couponservice.coupon.application.port.in.UseCouponUseCase;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.apache.kafka.clients.consumer.Consumer;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.core.ConsumerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.testcontainers.junit.jupiter.Testcontainers;
import tools.jackson.databind.json.JsonMapper;

/**
 * coupon-service (ADR 0028): 선착순 받기(동시 요청에도 수량만큼, 사람마다 한 장, 소진 뒤 재요청은 받은 쿠폰),
 * coupon.command(UseCoupon, RestoreCoupon) → 사용·복원 → outbox → relay → coupon.reply, 같은 쿠폰 동시 사용은 하나만
 */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@Testcontainers(disabledWithoutDocker = true)
class CouponIntegrationTest {

    /** 신규가입 쿠폰 (V2) */
    private static final UUID SIGNUP_COUPON = UUID.fromString("01900000-0000-7000-8004-000000000001");

    @Autowired
    IssueSignupCouponsUseCase signupCoupons;

    @Autowired
    ManageCouponsUseCase manage;

    @Autowired
    ClaimCouponUseCase claim;

    @Autowired
    CouponQueryUseCase query;

    @Autowired
    UseCouponUseCase useCoupon;

    @Autowired
    KafkaTemplate<String, String> kafkaTemplate;

    @Autowired
    ConsumerFactory<String, String> consumerFactory;

    @Autowired
    JsonMapper json;

    @Autowired
    JdbcTemplate jdbc;

    private AdminCouponResult newCoupon(int quantity) {
        Instant now = Instant.now();
        return manage.create(new CreateCouponCommand(
                "3천원 할인", 3_000, 10_000, quantity, null, now.plus(Duration.ofDays(1)), now.plus(Duration.ofDays(30))));
    }

    private static <T> List<T> concurrently(List<Callable<T>> tasks) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(tasks.size());
        CountDownLatch start = new CountDownLatch(1);
        try {
            List<Future<T>> futures = new ArrayList<>();
            for (Callable<T> task : tasks) {
                futures.add(pool.submit(() -> {
                    start.await();
                    return task.call();
                }));
            }
            start.countDown();
            List<T> results = new ArrayList<>();
            for (Future<T> f : futures) {
                results.add(f.get());
            }
            return results;
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void firstComeClaims_neverExceedQuantity_andOnePerUser() throws Exception {
        AdminCouponResult coupon = newCoupon(5);
        List<UUID> users = new ArrayList<>();
        List<Callable<String>> tasks = new ArrayList<>();
        for (int i = 0; i < 20; i++) {
            UUID user = UUID.randomUUID();
            users.add(user);
            tasks.add(() -> {
                try {
                    return claim.claim(user, coupon.id()).created() ? "created" : "existing";
                } catch (CouponNotClaimableException e) {
                    return e.reason().name();
                }
            });
        }

        List<String> results = concurrently(tasks);

        assertThat(results.stream().filter("created"::equals)).hasSize(5);
        assertThat(results.stream().filter("SOLD_OUT"::equals)).hasSize(15);
        assertThat(jdbc.queryForObject("select issued_quantity from coupons where id = ?", Integer.class, coupon.id()))
                .isEqualTo(5);
        assertThat(jdbc.queryForObject(
                        "select count(*) from user_coupons where coupon_id = ?", Integer.class, coupon.id()))
                .isEqualTo(5);

        // 소진 뒤 이미 받은 사람이 다시 보내면 받은 쿠폰을 그대로 (응답을 잃은 재요청)
        UUID winner = users.get(results.indexOf("created"));
        ClaimCouponResult again = claim.claim(winner, coupon.id());
        assertThat(again.created()).isFalse();
        assertThat(again.coupon().couponId()).isEqualTo(coupon.id());
    }

    @Test
    void sameUserConcurrently_getsOneCoupon_andQuantityCountsOnce() throws Exception {
        AdminCouponResult coupon = newCoupon(10);
        UUID user = UUID.randomUUID();
        List<Callable<ClaimCouponResult>> tasks = new ArrayList<>();
        for (int i = 0; i < 5; i++) {
            tasks.add(() -> claim.claim(user, coupon.id()));
        }

        List<ClaimCouponResult> results = concurrently(tasks);

        assertThat(results.stream().filter(ClaimCouponResult::created)).hasSize(1);
        assertThat(results.stream().map(r -> r.coupon().id()).distinct()).hasSize(1);
        assertThat(jdbc.queryForObject("select issued_quantity from coupons where id = ?", Integer.class, coupon.id()))
                .as("롤백된 시도는 수량을 세지 않는다")
                .isEqualTo(1);
        assertThat(query.mine(user)).hasSize(1);
    }

    @Test
    void sameUserConcurrently_onLastCoupon_allGetTheSameCoupon_notSoldOut() throws Exception {
        AdminCouponResult coupon = newCoupon(1);
        UUID user = UUID.randomUUID();
        List<Callable<ClaimCouponResult>> tasks = new ArrayList<>();
        for (int i = 0; i < 5; i++) {
            tasks.add(() -> claim.claim(user, coupon.id()));
        }

        List<ClaimCouponResult> results = concurrently(tasks);

        assertThat(results.stream().filter(ClaimCouponResult::created)).hasSize(1);
        assertThat(results.stream().map(r -> r.coupon().id()).distinct())
                .as("마지막 한 장을 같은 사람이 동시에 요청해도 소진(409)이 아니라 받은 쿠폰")
                .hasSize(1);
        assertThat(jdbc.queryForObject("select issued_quantity from coupons where id = ?", Integer.class, coupon.id()))
                .isEqualTo(1);
    }

    @Test
    void sameCouponOnTwoOrdersConcurrently_onlyOneUses() throws Exception {
        AdminCouponResult coupon = newCoupon(1);
        UUID user = UUID.randomUUID();
        UUID userCouponId = claim.claim(user, coupon.id()).coupon().id();
        UUID a = UUID.randomUUID(), b = UUID.randomUUID();

        concurrently(List.<Callable<Void>>of(
                () -> {
                    useCoupon.use(UUID.randomUUID(), new UseCouponCommand(a, user, userCouponId, 3_000, 10_000));
                    return null;
                },
                () -> {
                    useCoupon.use(UUID.randomUUID(), new UseCouponCommand(b, user, userCouponId, 3_000, 10_000));
                    return null;
                }));

        List<String> statuses =
                jdbc.queryForList("select status from coupon_usages where order_id in (?, ?)", String.class, a, b);
        assertThat(statuses).containsExactlyInAnyOrder("USED", "REJECTED");
        assertThat(jdbc.queryForObject(
                        "select reason from coupon_usages where order_id in (?, ?) and " + "status = 'REJECTED'",
                        String.class,
                        a,
                        b))
                .isEqualTo("ALREADY_USED");
    }

    @Test
    void useAndRestore_overKafka_repliesThroughOutbox() {
        AdminCouponResult coupon = newCoupon(10);
        UUID user = UUID.randomUUID();
        UUID userCouponId = claim.claim(user, coupon.id()).coupon().id();
        UUID first = UUID.randomUUID(), second = UUID.randomUUID();

        try (Consumer<String, String> replies = consumerFactory.createConsumer("test-" + UUID.randomUUID(), "t")) {
            replies.subscribe(List.of(Topics.COUPON_REPLY));

            // 주문이 다르면 파티션이 달라 순서가 보장되지 않으므로 응답을 하나씩 기다린다
            send(
                    first,
                    UseCoupon.TYPE,
                    json.writeValueAsString(new UseCoupon(first, user, userCouponId, 3_000, 12_000)));
            assertThat(header(awaitReply(replies, first))).isEqualTo(CouponUsed.TYPE);

            send(
                    second,
                    UseCoupon.TYPE,
                    json.writeValueAsString(new UseCoupon(second, user, userCouponId, 3_000, 12_000)));
            ConsumerRecord<String, String> failed = awaitReply(replies, second);
            assertThat(header(failed)).isEqualTo(CouponUseFailed.TYPE);
            assertThat(json.readValue(failed.value(), CouponUseFailed.class).reason())
                    .isEqualTo("ALREADY_USED");

            send(first, RestoreCoupon.TYPE, json.writeValueAsString(new RestoreCoupon(first)));
            assertThat(header(awaitReply(replies, first))).isEqualTo(CouponRestored.TYPE);
        }
        assertThat(query.mine(user))
                .singleElement()
                .satisfies(c -> assertThat(c.status()).as("복원돼 다시 쓸 수 있다").isEqualTo("ISSUED"));
    }

    @Test
    void 가입하면_신규가입_쿠폰을_한_장만_준다_같은_가입이_다시_와도() {
        UUID user = UUID.randomUUID();
        UUID messageId = UUID.randomUUID();
        int before = signupIssued();
        String event = json.writeValueAsString(new UserRegistered(user, Instant.now()));

        sendRegistered(user, messageId, event);
        await().atMost(Duration.ofSeconds(60)).until(() -> !query.mine(user).isEmpty());
        sendRegistered(user, messageId, event);
        UUID last = UUID.randomUUID();
        sendRegistered(user, last, event);
        await().atMost(Duration.ofSeconds(60))
                .until(() -> jdbc.queryForObject(
                                "select count(*) from processed_message where message_id = ?", Integer.class, last)
                        == 1);

        assertThat(query.mine(user)).singleElement().satisfies(c -> {
            assertThat(c.couponId()).isEqualTo(SIGNUP_COUPON);
            assertThat(c.discountAmount()).isEqualTo(3_000);
            assertThat(c.minOrderAmount()).isEqualTo(30_000);
            assertThat(c.status()).isEqualTo("ISSUED");
        });
        assertThat(signupIssued() - before).as("받은 만큼만 센다").isEqualTo(1);
    }

    @Test
    void 쿠폰을_시작하기_전에_가입한_회원에게는_주지_않는다() {
        UUID user = UUID.randomUUID();

        signupCoupons.issue(UUID.randomUUID(), user, Instant.now().minus(Duration.ofDays(1)));

        assertThat(query.mine(user)).isEmpty();
    }

    @Test
    void 신규가입_쿠폰은_쿠폰함에_나오지_않고_직접_받을_수_없다() {
        UUID user = UUID.randomUUID();

        assertThat(query.claimable(user)).noneMatch(c -> c.id().equals(SIGNUP_COUPON));
        assertThatThrownBy(() -> claim.claim(user, SIGNUP_COUPON)).isInstanceOf(CouponNotFoundException.class);
        assertThat(query.mine(user)).isEmpty();
    }

    /** 화면(frontend/apps/web/src/lib/events.ts)에 적힌 조건과 같아야 한다 */
    @Test
    void 이벤트_쿠폰은_누구나_받을_수_있다() {
        UUID user = UUID.randomUUID();

        MyCouponResult everyone = claim.claim(user, UUID.fromString("01900000-0000-7000-8004-000000000002"))
                .coupon();
        MyCouponResult firstCome = claim.claim(user, UUID.fromString("01900000-0000-7000-8004-000000000003"))
                .coupon();

        assertThat(everyone.discountAmount()).isEqualTo(2_000);
        assertThat(everyone.minOrderAmount()).isEqualTo(20_000);
        assertThat(firstCome.discountAmount()).isEqualTo(5_000);
        assertThat(firstCome.minOrderAmount()).isEqualTo(50_000);
    }

    private int signupIssued() {
        return jdbc.queryForObject("select issued_quantity from coupons where id = ?", Integer.class, SIGNUP_COUPON);
    }

    private void sendRegistered(UUID user, UUID messageId, String value) {
        ProducerRecord<String, String> record = new ProducerRecord<>(Topics.AUTH_EVENTS, user.toString(), value);
        record.headers().add(MessageHeaders.ID, messageId.toString().getBytes(StandardCharsets.UTF_8));
        record.headers().add(MessageHeaders.TYPE, UserRegistered.TYPE.getBytes(StandardCharsets.UTF_8));
        kafkaTemplate.send(record);
    }

    private static ConsumerRecord<String, String> awaitReply(Consumer<String, String> replies, UUID orderId) {
        List<ConsumerRecord<String, String>> got = new ArrayList<>();
        await().atMost(Duration.ofSeconds(60)).until(() -> {
            replies.poll(Duration.ofMillis(200)).forEach(r -> {
                if (r.key().equals(orderId.toString())) {
                    got.add(r);
                }
            });
            return !got.isEmpty();
        });
        assertThat(got).hasSize(1);
        return got.getFirst();
    }

    private void send(UUID orderId, String type, String value) {
        ProducerRecord<String, String> record = new ProducerRecord<>(Topics.COUPON_COMMAND, orderId.toString(), value);
        record.headers().add(MessageHeaders.ID, UUID.randomUUID().toString().getBytes(StandardCharsets.UTF_8));
        record.headers().add(MessageHeaders.TYPE, type.getBytes(StandardCharsets.UTF_8));
        kafkaTemplate.send(record);
    }

    private static String header(ConsumerRecord<String, String> record) {
        return new String(record.headers().lastHeader(MessageHeaders.TYPE).value(), StandardCharsets.UTF_8);
    }
}
