package com.klmin.commerce.searchservice;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import com.klmin.commerce.contract.MessageHeaders;
import com.klmin.commerce.contract.Topics;
import com.klmin.commerce.contract.inventory.StockAvailabilityChanged;
import com.klmin.commerce.contract.review.ProductRatingChanged;
import com.klmin.commerce.searchservice.product.application.port.in.ProductSearchResult;
import com.klmin.commerce.searchservice.product.application.port.in.SearchProductsQuery;
import com.klmin.commerce.searchservice.product.application.port.in.SearchProductsUseCase;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.header.internals.RecordHeader;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.kafka.core.KafkaTemplate;
import org.testcontainers.junit.jupiter.Testcontainers;

/**
 * product.cdc.products → 리스너 → Elasticsearch → 검색 API 까지 (ADR 0010).
 * 같은 상품의 옛 변경이 늦게 와도 검색 결과가 되돌아가지 않고, tombstone 이면 빠진다
 */
@SpringBootTest(properties = "management.logging.export.enabled=false")
@Import(TestcontainersConfiguration.class)
@Testcontainers(disabledWithoutDocker = true)
class ProductCdcIndexingIntegrationTest {

    private static final String TOPIC = "product.cdc.products";
    private static final UUID KEYBOARD = UUID.fromString("01900000-0000-7000-8000-000000000101");
    private static final UUID MARKER = UUID.fromString("01900000-0000-7000-8000-000000000102");

    @Autowired
    KafkaTemplate<String, String> kafka;

    @Autowired
    SearchProductsUseCase search;

    private void send(UUID id, String value, long lsn) {
        ProducerRecord<String, String> record = new ProducerRecord<>(TOPIC, id.toString(), value);
        record.headers().add(new RecordHeader("__lsn", String.valueOf(lsn).getBytes(StandardCharsets.UTF_8)));
        record.headers()
                .add(new RecordHeader(
                        "__source_ts_ms",
                        String.valueOf(System.currentTimeMillis()).getBytes(StandardCharsets.UTF_8)));
        kafka.send(record).join();
    }

    private static String row(UUID id, String name, long price, boolean onSale) {
        return "{\"id\":\"" + id + "\",\"name\":\"" + name + "\",\"description\":\"\",\"price\":" + price
                + ",\"on_sale\":" + onSale + ",\"updated_at\":\"2026-11-25T05:00:00Z\"}";
    }

    private List<ProductSearchResult.Item> find(String keyword) {
        return search.search(new SearchProductsQuery(keyword, null, null, false, null, 0, 20))
                .items();
    }

    @Test
    void indexesChanges_ignoresLateOldChange_andRemovesOnTombstone() {
        send(KEYBOARD, row(KEYBOARD, "통합 시험 키보드", 30_000, true), 1_000);
        send(KEYBOARD, row(KEYBOARD, "통합 시험 키보드", 31_000, true), 1_001);
        // 늦게 온 옛 변경
        send(KEYBOARD, row(KEYBOARD, "통합 시험 키보드", 29_000, true), 999);
        // 처리 순서 표시용 (같은 파티션이 아니어도 위 셋이 끝날 시간을 준다)
        // 마커는 9-3 에 더한 열(카테고리·이미지 key)까지 있는 행
        send(
                MARKER,
                row(MARKER, "통합 시험 마커", 1_000, true)
                        .replace(
                                "}",
                                ",\"category_code\":\"kitchen\",\"image_key\":\"products/" + MARKER + "/seed.svg\"}"),
                1_000);

        await().atMost(Duration.ofSeconds(30)).untilAsserted(() -> {
            assertThat(find("통합 시험 마커")).hasSize(1);
            assertThat(find("통합 시험 키보드"))
                    .singleElement()
                    .satisfies(i -> assertThat(i.price()).isEqualTo(31_000));
            assertThat(search.search(new SearchProductsQuery("통합 시험", null, null, false, null, 0, 20, "kitchen"))
                            .items())
                    .singleElement()
                    .satisfies(i -> {
                        assertThat(i.id()).isEqualTo(MARKER);
                        assertThat(i.imagePath()).isEqualTo("/products/" + MARKER + "/images/seed.svg");
                    });
        });

        send(KEYBOARD, null, 1_002);
        await().atMost(Duration.ofSeconds(30))
                .untilAsserted(() -> assertThat(find("통합 시험 키보드")).isEmpty());
    }

    private static final UUID MUG = UUID.fromString("01900000-0000-7000-8000-000000000103");

    private void sendStock(UUID id, boolean inStock, long version, String type) {
        String value = "{\"productId\":\"" + id + "\",\"inStock\":" + inStock + ",\"version\":" + version
                + ",\"occurredAt\":\"2026-12-03T00:00:00Z\"}";
        ProducerRecord<String, String> record = new ProducerRecord<>(Topics.INVENTORY_EVENTS, id.toString(), value);
        record.headers()
                .add(new RecordHeader(
                        MessageHeaders.ID, UUID.randomUUID().toString().getBytes(StandardCharsets.UTF_8)));
        if (type != null) {
            record.headers().add(new RecordHeader(MessageHeaders.TYPE, type.getBytes(StandardCharsets.UTF_8)));
        }
        kafka.send(record).join();
    }

    // inventory.events → 같은 문서의 재고 필드 (ADR 0025). 상품보다 먼저 와도 되고, 늦게 온 옛 version 은 되돌리지 못한다.
    // type 헤더가 없는 메시지는 DLT 로 가고 뒤 메시지를 막지 않는다
    @Test
    void stockEvents_marksInStock_ignoresOldVersion_andBadMessageDoesNotBlock() {
        sendStock(MUG, true, 1, StockAvailabilityChanged.TYPE);
        send(MUG, row(MUG, "통합 시험 머그", 9_000, true), 2_000);
        await().atMost(Duration.ofSeconds(30))
                .untilAsserted(() -> assertThat(find("통합 시험 머그"))
                        .singleElement()
                        .satisfies(i -> assertThat(i.inStock()).isTrue()));

        sendStock(MUG, false, 3, null); // type 없음 → DLT
        sendStock(MUG, false, 2, StockAvailabilityChanged.TYPE);
        sendStock(MUG, true, 1, StockAvailabilityChanged.TYPE); // 늦게 온 옛 version
        await().atMost(Duration.ofSeconds(30)).untilAsserted(() -> {
            assertThat(find("통합 시험 머그"))
                    .singleElement()
                    .satisfies(i -> assertThat(i.inStock()).isFalse());
            assertThat(search.search(new SearchProductsQuery("통합 시험 머그", null, null, false, null, 0, 20, null, true))
                            .items())
                    .isEmpty();
        });
    }

    // review.events → 같은 문서의 평점 필드 (ADR 0054). 늦게 온 옛 version 은 순서를 되돌리지 못한다
    @Test
    void ratingEvents_changeOrder_andIgnoreOldVersion() {
        UUID few = UUID.fromString("01900000-0000-7000-8000-000000000104");
        UUID many = UUID.fromString("01900000-0000-7000-8000-000000000105");
        send(few, row(few, "평점 시험 적음", 1_000, true), 3_000);
        send(many, row(many, "평점 시험 많음", 1_000, true), 3_001);
        sendRating(few, 1, 5, 1, 1);
        sendRating(many, 100, 480, 0, 2);
        await().atMost(Duration.ofSeconds(30)).untilAsserted(() -> {
            assertThat(sorted("rating")).containsExactly(few, many);
            assertThat(sorted("reviews")).containsExactly(many, few);
        });

        sendRating(many, 1, 1, 1, 1); // 늦게 온 옛 version
        sendRating(few, 200, 800, 200, 2);
        await().atMost(Duration.ofSeconds(30)).untilAsserted(() -> {
            assertThat(sorted("rating")).containsExactly(many, few);
            assertThat(sorted("reviews")).containsExactly(few, many);
        });
        sendRating(few, 0, 0, 0, 3);
        await().atMost(Duration.ofSeconds(30))
                .untilAsserted(() -> assertThat(sorted("reviews")).containsExactly(many, few));
    }

    private List<UUID> sorted(String sort) {
        return search.search(new SearchProductsQuery("평점 시험", null, null, false, sort, 0, 20)).items().stream()
                .map(ProductSearchResult.Item::id)
                .toList();
    }

    private void sendRating(UUID id, long ratings, long sum, long reviews, long version) {
        String value = "{\"productId\":\"" + id + "\",\"ratings\":" + ratings + ",\"ratingSum\":" + sum
                + ",\"reviews\":" + reviews + ",\"version\":" + version + ",\"occurredAt\":\"2026-12-26T00:00:00Z\"}";
        ProducerRecord<String, String> record = new ProducerRecord<>(Topics.REVIEW_EVENTS, id.toString(), value);
        record.headers()
                .add(new RecordHeader(MessageHeaders.TYPE, ProductRatingChanged.TYPE.getBytes(StandardCharsets.UTF_8)));
        kafka.send(record).join();
    }
}
