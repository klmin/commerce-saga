package com.klmin.commerce.orderservice;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import com.klmin.commerce.contract.MessageHeaders;
import com.klmin.commerce.contract.Topics;
import com.klmin.commerce.contract.review.ProductRatingChanged;
import com.klmin.commerce.orderservice.review.application.port.in.ModerateReviewsUseCase;
import com.klmin.commerce.orderservice.review.application.port.in.MyReviewUseCase;
import com.klmin.commerce.orderservice.review.application.port.in.ReconcileRatingsUseCase;
import com.klmin.commerce.orderservice.review.domain.ReviewContent;
import com.klmin.commerce.orderservice.review.domain.ReviewReply;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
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
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.kafka.core.ConsumerFactory;
import org.testcontainers.junit.jupiter.Testcontainers;
import tools.jackson.databind.json.JsonMapper;

/** 평점 합계 변경 → outbox → relay → review.events (ADR 0054) */
@SpringBootTest(properties = "management.logging.export.enabled=false")
@Import({TestcontainersConfiguration.class, StubProductCatalogConfiguration.class})
@Testcontainers(disabledWithoutDocker = true)
class RatingEventsIntegrationTest {

    @Autowired
    MyReviewUseCase mine;

    @Autowired
    ModerateReviewsUseCase moderation;

    @Autowired
    ReconcileRatingsUseCase ratings;

    @Autowired
    ConsumerFactory<String, String> consumerFactory;

    @Autowired
    JsonMapper json;

    @Autowired
    JdbcClient jdbc;

    private final UUID product = UUID.randomUUID();
    private final UUID admin = UUID.randomUUID();
    private final List<ConsumerRecord<String, String>> received = new ArrayList<>();
    private Consumer<String, String> consumer;

    @BeforeEach
    void subscribe() {
        consumer = consumerFactory.createConsumer("test-" + UUID.randomUUID(), "test");
        consumer.subscribe(List.of(Topics.REVIEW_EVENTS));
    }

    @AfterEach
    void close() {
        consumer.close();
    }

    @Test
    void 쓰기_고치기_숨기기_다시_보이기_지우기마다_바뀐_합계를_version_순서로_알린다() {
        UUID user = UUID.randomUUID();
        UUID id = insert(user, 5, "글");
        mine.write(user, product, new ReviewContent(4, "글"));
        mine.write(user, product, new ReviewContent(4, ""));
        moderation.setHidden(id, true, admin);
        moderation.setHidden(id, false, admin);
        mine.delete(user, product);

        List<ProductRatingChanged> events = awaitEvents(5);
        assertThat(events)
                .extracting(e -> List.of(e.version(), e.ratings(), e.ratingSum(), e.reviews()))
                .containsExactly(
                        List.of(1L, 1L, 4L, 1L),
                        List.of(2L, 1L, 4L, 0L),
                        List.of(3L, 0L, 0L, 0L),
                        List.of(4L, 1L, 4L, 0L),
                        List.of(5L, 0L, 0L, 0L));
        assertThat(received)
                .allSatisfy(r -> assertThat(new String(
                                r.headers().lastHeader(MessageHeaders.TYPE).value(), StandardCharsets.UTF_8))
                        .isEqualTo(ProductRatingChanged.TYPE));
    }

    @Test
    void 합계가_그대로면_알리지_않는다() {
        UUID user = UUID.randomUUID();
        UUID id = insert(user, 5, "글");
        mine.write(user, product, new ReviewContent(5, "고친 글"));
        mine.write(user, product, new ReviewContent(5, "또 고친 글"));
        moderation.reply(id, new ReviewReply("고맙습니다"), admin);
        moderation.setHidden(id, false, admin);
        ratings.reconcile();

        awaitEvents(1);
        assertNoMoreThan(1);
    }

    @Test
    void 지운_리뷰가_없으면_합계_행도_만들지_않는다() {
        mine.delete(UUID.randomUUID(), product);

        assertThat(jdbc.sql("select count(*) from product_ratings where product_id = ?")
                        .param(product)
                        .query(Long.class)
                        .single())
                .isZero();
    }

    @Test
    void 여럿이_동시에_고쳐도_마지막_version_의_합계가_지금_리뷰와_같다() {
        List<UUID> users =
                IntStream.range(0, 8).mapToObj(i -> UUID.randomUUID()).toList();
        users.forEach(user -> insert(user, 1, "글"));
        CompletableFuture.allOf(users.stream()
                        .map(user ->
                                CompletableFuture.runAsync(() -> mine.write(user, product, new ReviewContent(5, "글"))))
                        .toArray(CompletableFuture[]::new))
                .join();

        await().atMost(Duration.ofSeconds(30)).untilAsserted(() -> {
            poll();
            assertThat(events()).last().returns(40L, ProductRatingChanged::ratingSum);
        });
        // 나중 version 이 옛 합계를 갖지 않는다
        assertThat(events()).extracting(ProductRatingChanged::ratingSum).isSorted();
        assertThat(events())
                .extracting(ProductRatingChanged::version)
                .isSorted()
                .doesNotHaveDuplicates();
    }

    @Test
    void 알린_적_없는_리뷰는_맞추기가_한_번만_알린다() {
        insert(UUID.randomUUID(), 5, "옛 리뷰");
        insert(UUID.randomUUID(), 2, "");
        ratings.reconcile();
        ratings.reconcile();

        ProductRatingChanged event = awaitEvents(1).getFirst();
        assertThat(event.ratings()).isEqualTo(2);
        assertThat(event.ratingSum()).isEqualTo(7);
        assertThat(event.reviews()).isEqualTo(1);
        assertThat(event.version()).isEqualTo(1);
        assertNoMoreThan(1);

        // 롤링 중 옛 버전이 지운 리뷰: 합계 표를 모르므로 다음 맞추기가 찾는다
        jdbc.sql("delete from reviews where product_id = ?").param(product).update();
        ratings.reconcile();
        assertThat(awaitEvents(2).getLast().ratings()).isZero();
    }

    @Test
    void 알린_합계를_비우는_V21_뒤에는_같은_합계를_다음_version_으로_다시_알린다() throws IOException {
        insert(UUID.randomUUID(), 5, "글");
        ratings.reconcile();
        awaitEvents(1);

        jdbc.sql(new ClassPathResource("db/migration/V21__reannounce_product_ratings.sql")
                        .getContentAsString(StandardCharsets.UTF_8))
                .update();
        ratings.reconcile();

        assertThat(awaitEvents(2).getLast())
                .returns(2L, ProductRatingChanged::version)
                .returns(1L, ProductRatingChanged::ratings)
                .returns(5L, ProductRatingChanged::ratingSum);
    }

    /** 이 기능을 모르는 옛 버전이 쓴 리뷰 */
    private UUID insert(UUID user, int rating, String body) {
        UUID id = UUID.randomUUID();
        jdbc.sql("""
                        insert into reviews (id, product_id, user_id, rating, body, created_at, updated_at)
                        values (?, ?, ?, ?, ?, now(), now())""").params(id, product, user, rating, body).update();
        return id;
    }

    private void poll() {
        consumer.poll(Duration.ofMillis(200)).forEach(r -> {
            if (product.toString().equals(r.key())) {
                received.add(r);
            }
        });
    }

    private List<ProductRatingChanged> events() {
        return received.stream()
                .map(r -> json.readValue(r.value(), ProductRatingChanged.class))
                .toList();
    }

    private List<ProductRatingChanged> awaitEvents(int count) {
        await().atMost(Duration.ofSeconds(30)).until(() -> {
            poll();
            return received.size() >= count;
        });
        return events();
    }

    private void assertNoMoreThan(int count) {
        long until = System.nanoTime() + Duration.ofSeconds(2).toNanos();
        while (System.nanoTime() < until) {
            poll();
        }
        assertThat(received).hasSize(count);
    }
}
