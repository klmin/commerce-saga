package com.klmin.commerce.searchservice.product.adapter.out.elasticsearch;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.klmin.commerce.searchservice.TestcontainersConfiguration;
import com.klmin.commerce.searchservice.common.error.DomainValidationException;
import com.klmin.commerce.searchservice.product.application.ProductDocumentRejectedException;
import com.klmin.commerce.searchservice.product.application.SearchStoreUnavailableException;
import com.klmin.commerce.searchservice.product.domain.SearchCriteria;
import com.klmin.commerce.searchservice.product.domain.SearchPage;
import com.klmin.commerce.searchservice.product.domain.SearchSort;
import com.klmin.commerce.searchservice.product.domain.SearchableProduct;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.web.client.RestClient;
import org.testcontainers.elasticsearch.ElasticsearchContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import tools.jackson.databind.json.JsonMapper;

/** 실제 Elasticsearch 로 색인 버전(외부 버전 = LSN)·한글 부분 검색·필터·정렬 확인 (ADR 0010) */
@Testcontainers(disabledWithoutDocker = true)
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class ElasticsearchProductAdapterTest {

    @Container
    static final ElasticsearchContainer ES = TestcontainersConfiguration.elasticsearch();

    private ElasticsearchProductAdapter adapter;

    // 상품 n 의 고정 UUID (1~5 는 시드 상품과 같은 값)
    private static UUID id(long n) {
        return UUID.fromString(String.format("01900000-0000-7000-8000-%012d", n));
    }

    private static SearchableProduct product(
            long n, String name, String description, long price, boolean onSale, String updatedAt) {
        return new SearchableProduct(id(n), name, description, price, onSale, Instant.parse(updatedAt));
    }

    private ElasticsearchProductAdapter adapter(String uri, String index) {
        return new ElasticsearchProductAdapter(
                RestClient.builder(),
                new ElasticsearchProperties(uri, index, Duration.ofSeconds(2), Duration.ofSeconds(5)),
                JsonMapper.builder().build());
    }

    private void refresh(String index) {
        RestClient.create("http://" + ES.getHttpHostAddress())
                .post()
                .uri("/" + index + "/_refresh")
                .retrieve()
                .toBodilessEntity();
    }

    private SearchPage search(String keyword, Long min, Long max, boolean onSaleOnly, SearchSort sort) {
        return adapter.search(new SearchCriteria(keyword, min, max, onSaleOnly, sort, 0, 20));
    }

    @BeforeAll
    void seed() {
        adapter = adapter("http://" + ES.getHttpHostAddress(), "products");
        adapter.save(
                new SearchableProduct(
                        id(1),
                        "무선 키보드",
                        "",
                        39_000,
                        true,
                        Instant.parse("2026-11-25T01:00:00Z"),
                        "digital",
                        "products/" + id(1) + "/seed.svg"),
                10);
        adapter.save(product(2, "무선 마우스", "", 25_000, true, "2026-11-25T02:00:00Z"), 10);
        adapter.save(product(3, "USB-C 허브", "", 18_000, true, "2026-11-25T03:00:00Z"), 10);
        adapter.save(
                new SearchableProduct(
                        id(4),
                        "한정판 키캡",
                        "재고 1개로 시작",
                        12_000,
                        true,
                        Instant.parse("2026-11-25T04:00:00Z"),
                        "kitchen",
                        null),
                10);
        adapter.save(product(5, "단종 모니터암", "", 45_000, false, "2026-11-25T05:00:00Z"), 10);
        refresh("products");
    }

    @Test
    void externalVersion_ignoresSameAndOlderChanges() {
        // 다른 시험의 건수에 섞이지 않게 별도 색인(별칭)으로
        ElasticsearchProductAdapter adapter = adapter("http://" + ES.getHttpHostAddress(), "versions");
        assertThat(adapter.save(product(9, "버전 시험", "", 1_000, true, "2026-11-25T00:00:00Z"), 100))
                .isTrue();
        // 같은 변경 재전달, 늦게 온 옛 변경 → 건너뜀
        assertThat(adapter.save(product(9, "버전 시험", "", 1_000, true, "2026-11-25T00:00:00Z"), 100))
                .isFalse();
        assertThat(adapter.save(product(9, "버전 시험", "", 500, true, "2026-11-25T00:00:00Z"), 50))
                .isFalse();
        assertThat(adapter.save(product(9, "버전 시험", "", 2_000, true, "2026-11-25T00:00:01Z"), 101))
                .isTrue();
        refresh("versions");

        assertThat(adapter.search(new SearchCriteria("버전 시험", null, null, true, null, 0, 20))
                        .items())
                .singleElement()
                .satisfies(p -> assertThat(p.price()).isEqualTo(2_000));

        assertThat(adapter.delete(id(9), 50L)).isFalse(); // 옛 삭제는 무시
        assertThat(adapter.delete(id(9), 102L)).isTrue();
        // 삭제 뒤에 재처리된 옛 행(DLT 재처리 등)은 삭제 표시 문서의 버전에 막혀 되살아나지 않는다
        assertThat(adapter.save(product(9, "버전 시험", "", 2_000, true, "2026-11-25T00:00:01Z"), 101))
                .isFalse();
        refresh("versions");
        assertThat(adapter.search(new SearchCriteria("버전 시험", null, null, false, null, 0, 20))
                        .items())
                .isEmpty();

        // 버전 없는 tombstone 은 영구히 막는다
        assertThat(adapter.save(product(10, "영구 삭제", "", 1_000, true, "2026-11-25T00:00:00Z"), 5))
                .isTrue();
        assertThat(adapter.delete(id(10), null)).isTrue();
        assertThat(adapter.save(product(10, "영구 삭제", "", 1_000, true, "2026-11-25T00:00:00Z"), 999_999_999L))
                .isFalse();
    }

    @Test
    void koreanPartialMatch_onNameOnly() {
        assertThat(search("키보", null, null, true, null).items())
                .extracting(SearchableProduct::id)
                .containsExactly(id(1));
        assertThat(search("무선", null, null, true, null).items())
                .extracting(SearchableProduct::id)
                .containsExactlyInAnyOrder(id(1), id(2));
        assertThat(search("usb", null, null, true, null).items())
                .extracting(SearchableProduct::id)
                .containsExactly(id(3));
        // 설명에만 있는 말로는 찾지 않는다 (ADR 0063)
        assertThat(search("재고", null, null, true, null).items()).isEmpty();
        // 모든 글자 조각이 있어야 한다 (키 + 캡 → 키캡만, 키보드는 아님)
        assertThat(search("키캡", null, null, true, null).items())
                .extracting(SearchableProduct::id)
                .containsExactly(id(4));
    }

    @Test
    void onSaleFilter_priceRange_andSorts() {
        assertThat(search(null, null, null, true, null).total()).isEqualTo(4);
        assertThat(search("모니터", null, null, true, null).items()).isEmpty();
        assertThat(search("모니터", null, null, false, null).items())
                .extracting(SearchableProduct::id)
                .containsExactly(id(5));

        assertThat(search(null, 15_000L, 30_000L, true, SearchSort.PRICE_ASC).items())
                .extracting(SearchableProduct::id)
                .containsExactly(id(3), id(2));
        assertThat(search(null, null, null, true, SearchSort.PRICE_DESC).items())
                .extracting(SearchableProduct::id)
                .startsWith(id(1), id(2));
        assertThat(search(null, null, null, true, SearchSort.NEWEST).items())
                .extracting(SearchableProduct::id)
                .startsWith(id(4), id(3));
    }

    // ---- 이어 읽기 (ADR 0060) ----

    private SearchPage after(ElasticsearchProductAdapter target, String keyword, SearchSort sort, String cursor) {
        return target.search(new SearchCriteria(keyword, null, null, true, sort, 0, 2, null, false, cursor));
    }

    private List<UUID> readAll(ElasticsearchProductAdapter target, String keyword, SearchSort sort, String cursor) {
        List<UUID> ids = new ArrayList<>();
        do {
            SearchPage page = after(target, keyword, sort, cursor);
            page.items().forEach(p -> ids.add(p.id()));
            cursor = page.nextCursor();
        } while (cursor != null);
        return ids;
    }

    /** 값이 같은 상품과 평점이 없는 상품이 섞여도 끝까지 한 번씩, 한 번에 읽은 것과 같은 순서로 나온다 */
    @ParameterizedTest
    @EnumSource(SearchSort.class)
    void cursor_readsEveryProductOnce_inTheSameOrder(SearchSort sort) {
        String index =
                "cursor-" + sort.name().toLowerCase(java.util.Locale.ROOT).replace('_', '-');
        ElasticsearchProductAdapter target = adapter("http://" + ES.getHttpHostAddress(), index);
        for (int n = 60; n < 67; n++) {
            target.save(product(n, "머그컵", "", n % 2 == 0 ? 1_000 : 2_000, true, "2026-12-01T00:00:00Z"), 1);
        }
        target.saveRating(id(61), 4.7, 3, 1);
        target.saveRating(id(62), 5.0, 1, 1);
        target.saveRating(id(63), 5.0, 1, 1);
        target.saveRating(id(64), null, 0, 1);
        target.saveSales(id(65), 7, 1);
        target.saveSales(id(66), 7, 1);
        target.saveSales(id(60), 0, 1);
        refresh(index);

        List<UUID> atOnce = target.search(new SearchCriteria("머그컵", null, null, true, sort, 0, 20)).items().stream()
                .map(SearchableProduct::id)
                .toList();
        assertThat(atOnce).hasSize(7);
        assertThat(readAll(target, "머그컵", sort, null)).containsExactlyElementsOf(atOnce);
    }

    /** page 로 읽으면 앞쪽 상품이 빠진 만큼 당겨져 하나를 건너뛴다. cursor 는 마지막으로 본 상품 다음부터라 건너뛰지 않는다 */
    @Test
    void cursor_doesNotSkip_whenEarlierProductDisappears() {
        ElasticsearchProductAdapter target = adapter("http://" + ES.getHttpHostAddress(), "cursor-shift");
        for (int n = 71; n <= 75; n++) {
            target.save(product(n, "접시", "", n, true, "2026-12-01T00:00:00Z"), 1);
        }
        refresh("cursor-shift");
        SearchPage first = after(target, null, SearchSort.PRICE_ASC, null);
        assertThat(first.items()).extracting(SearchableProduct::id).containsExactly(id(71), id(72));

        target.delete(id(71), 2L);
        refresh("cursor-shift");

        assertThat(target.search(new SearchCriteria(null, null, null, true, SearchSort.PRICE_ASC, 1, 2))
                        .items())
                .extracting(SearchableProduct::id)
                .doesNotContain(id(73));
        assertThat(readAll(target, null, SearchSort.PRICE_ASC, first.nextCursor()))
                .containsExactly(id(73), id(74), id(75));
    }

    /** 이어 읽는 사이 다른 상품이 늘어도 관련도 점수가 그대로라, 같은 점수의 나머지를 건너뛰지 않는다 */
    @Test
    void relevanceCursor_doesNotSkip_whenOtherProductsAreAdded() {
        ElasticsearchProductAdapter target = adapter("http://" + ES.getHttpHostAddress(), "cursor-score");
        for (int n = 81; n <= 85; n++) {
            target.save(product(n, "유리 화병", "", 1_000, true, "2026-12-01T00:00:00Z"), 1);
        }
        refresh("cursor-score");
        SearchPage first = after(target, "화병", SearchSort.RELEVANCE, null);

        for (int n = 100; n < 130; n++) {
            target.save(product(n, "스테인리스 물병과 뚜껑 세트", "", 1_000, true, "2026-12-01T00:00:00Z"), 1);
        }
        refresh("cursor-score");

        assertThat(readAll(target, "화병", SearchSort.RELEVANCE, first.nextCursor()))
                .containsExactly(id(83), id(84), id(85));
    }

    /** 단어마다 이름이나 카테고리에 있으면 찾는다. 이름에 맞는 상품이 카테고리로 맞은 상품보다 앞이다 (ADR 0063) */
    @Test
    void words_matchNameOrCategory_andNameComesFirst() {
        ElasticsearchProductAdapter target = adapter("http://" + ES.getHttpHostAddress(), "relevance");
        target.save(inCategory(91, "무선 키보드", "digital"), 1);
        target.save(inCategory(92, "디지털 체중계", "beauty"), 1);
        target.save(inCategory(93, "키보드 모양 쿠션", "living"), 1);
        target.save(inCategory(94, "요가 매트", "sports"), 1);
        target.save(inCategory(90, "키보드용 무선 받침", "etc"), 1);
        refresh("relevance");

        assertThat(readAll(target, "디지털 키보드", SearchSort.RELEVANCE, null)).containsExactly(id(91));
        assertThat(readAll(target, "키보드  디지털", SearchSort.RELEVANCE, null)).containsExactly(id(91));
        assertThat(readAll(target, "디지털", SearchSort.RELEVANCE, null)).containsExactly(id(92), id(91));
        assertThat(readAll(target, "주방 키보드", SearchSort.RELEVANCE, null)).isEmpty();
        for (String keyword : List.of("스포츠", "레저 매트", "스포츠·레저")) {
            assertThat(readAll(target, keyword, SearchSort.RELEVANCE, null))
                    .as(keyword)
                    .containsExactly(id(94));
        }
        assertThat(readAll(target, "기타", SearchSort.RELEVANCE, null)).isEmpty();
        // 이어져 있는 이름이 흩어진 이름보다 앞이다
        assertThat(readAll(target, "무선 키보드", SearchSort.RELEVANCE, null)).containsExactly(id(91), id(90));
    }

    private static SearchableProduct inCategory(long n, String name, String category) {
        return new SearchableProduct(
                id(n), name, "", 1_000, true, Instant.parse("2026-12-01T00:00:00Z"), category, null);
    }

    // ---- 띄어쓰기와 최신순 (ADR 0062) ----

    @Test
    void spacingAndSymbols_doNotMatter() {
        ElasticsearchProductAdapter target = adapter("http://" + ES.getHttpHostAddress(), "spacing");
        target.save(product(141, "무선 키보드", "", 1_000, true, "2026-12-01T00:00:00Z"), 1);
        target.save(product(142, "USB-C 허브", "", 1_000, true, "2026-12-01T00:00:00Z"), 1);
        target.save(product(143, "키보드 받침", "무선 제품도 됩니다", 1_000, true, "2026-12-01T00:00:00Z"), 1);
        refresh("spacing");

        for (String keyword : List.of("무선키보드", "무선 키보드", "무 선 키보드", "키보드 무선")) {
            assertThat(readAll(target, keyword, SearchSort.RELEVANCE, null))
                    .as(keyword)
                    .containsExactly(id(141));
        }
        for (String keyword : List.of("usbc", "USB-C허브", "usb c 허브")) {
            assertThat(readAll(target, keyword, SearchSort.RELEVANCE, null))
                    .as(keyword)
                    .containsExactly(id(142));
        }
        assertThat(readAll(target, "무선마우스", SearchSort.RELEVANCE, null)).isEmpty();
        // 글자와 숫자가 없는 검색어는 전체가 아니라 결과 없음
        assertThat(readAll(target, "-!", SearchSort.RELEVANCE, null)).isEmpty();

        // 이름을 바꾸면 옛 이름으로는 찾히지 않는다
        target.save(product(141, "유선 키보드", "", 1_000, true, "2026-12-01T00:00:00Z"), 2);
        refresh("spacing");
        assertThat(readAll(target, "무선키보드", SearchSort.RELEVANCE, null)).isEmpty();
        assertThat(readAll(target, "유선키보드", SearchSort.RELEVANCE, null)).containsExactly(id(141));
    }

    @Test
    void newest_isRegistrationOrder_notLastEdit() {
        ElasticsearchProductAdapter target = adapter("http://" + ES.getHttpHostAddress(), "newest");
        for (int n = 151; n <= 153; n++) {
            target.save(product(n, "상품", "", 1_000, true, "2026-12-01T00:00:00Z"), 1);
        }
        // 가장 먼저 등록한 상품의 가격을 고쳐도 앞으로 오지 않는다
        target.save(product(151, "상품", "", 900, true, "2026-12-20T00:00:00Z"), 2);
        refresh("newest");

        assertThat(readAll(target, null, SearchSort.NEWEST, null)).containsExactly(id(153), id(152), id(151));
    }

    /** 이 필드가 없던 색인은 뜰 때 채운다. product_version 이 없는 옛 문서는 건드리지 않아 _version(= LSN)이 그대로다 */
    @Test
    void existingProducts_getCompactNameAtStartup() throws InterruptedException {
        RestClient es = RestClient.create("http://" + ES.getHttpHostAddress());
        es.put()
                .uri("/legacy16-v1")
                .contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                .body("""
                {"aliases": {"legacy16": {}}, "settings": {"index": {"max_ngram_diff": 1}, "analysis": {"tokenizer": {"n": {"type": "ngram",
                  "min_gram": 1, "max_gram": 2, "token_chars": ["letter", "digit"]}}, "analyzer": {"ngram": {"type": "custom",
                  "tokenizer": "n", "filter": ["lowercase"]}}}}, "mappings": {"dynamic": "strict", "properties": {
                  "id": {"type": "keyword"}, "name": {"type": "text", "analyzer": "ngram"},
                  "description": {"type": "text", "analyzer": "ngram"}, "price": {"type": "long"},
                  "onSale": {"type": "boolean"}, "updatedAt": {"type": "date"}, "deleted": {"type": "boolean"},
                  "product_version": {"type": "long", "index": false}}}}
                """)
                .retrieve()
                .toBodilessEntity();
        String fields = "\"description\":\"\",\"price\":1000,\"onSale\":true,\"updatedAt\":\"2026-11-25T00:00:00Z\"";
        legacyPut(
                es,
                "legacy16",
                161,
                "{\"id\":\"" + id(161) + "\",\"name\":\"USB-C 충전기\",\"product_version\":100," + fields + "}",
                7);
        legacyPut(es, "legacy16", 162, "{\"id\":\"" + id(162) + "\",\"name\":\"USB-C 선\"," + fields + "}", 100);
        refresh("legacy16");
        ElasticsearchProductAdapter target = adapter("http://" + ES.getHttpHostAddress(), "legacy16");

        List<UUID> found = List.of();
        for (int i = 0; i < 100 && found.isEmpty(); i++) {
            found = readAll(target, "usbc충전기", SearchSort.RELEVANCE, null);
            Thread.sleep(100);
        }
        assertThat(found).containsExactly(id(161));
        assertThat(target.save(product(161, "옛 이름", "", 1, true, "2026-11-25T00:00:00Z"), 100))
                .isFalse();
        assertThat(target.save(product(162, "옛 이름", "", 1, true, "2026-11-25T00:00:00Z"), 100))
                .isFalse();
    }

    @Test
    void lastPage_hasNoCursor_evenWhenFull() {
        SearchPage page = adapter.search(new SearchCriteria(null, null, null, true, null, 0, 4));

        assertThat(page.items()).hasSize(4);
        assertThat(page.nextCursor()).isNull();
        // page 로 읽는 마지막 창(10,000건 끝)도 ES 의 한도를 넘기지 않는다
        assertThat(adapter.search(new SearchCriteria(null, null, null, true, null, 99, 100))
                        .items())
                .isEmpty();
    }

    @Test
    void brokenCursor_orOneFromAnotherSort_isRejected() {
        String cursor = after(adapter, null, SearchSort.PRICE_ASC, null).nextCursor();
        String wrongValues = java.util.Base64.getUrlEncoder()
                .encodeToString("PRICE_ASC:[\"a\"]".getBytes(java.nio.charset.StandardCharsets.UTF_8));

        assertThat(cursor).isNotNull();
        assertThatThrownBy(() -> after(adapter, null, SearchSort.PRICE_DESC, cursor))
                .isInstanceOf(DomainValidationException.class);
        for (String broken : List.of("!!", "abcd", "a".repeat(501), wrongValues)) {
            assertThatThrownBy(() -> after(adapter, null, SearchSort.PRICE_ASC, broken))
                    .isInstanceOf(DomainValidationException.class);
        }
    }

    @Test
    void categoryFilter_andImageKey() {
        assertThat(adapter.search(new SearchCriteria(null, null, null, true, null, 0, 20, "digital"))
                        .items())
                .singleElement()
                .satisfies(p -> {
                    assertThat(p.id()).isEqualTo(id(1));
                    assertThat(p.category()).isEqualTo("digital");
                    assertThat(p.imagePath()).isEqualTo("/products/" + id(1) + "/images/seed.svg");
                });
        assertThat(adapter.search(new SearchCriteria("키", null, null, true, null, 0, 20, "kitchen"))
                        .items())
                .extracting(SearchableProduct::id)
                .containsExactly(id(4));
        assertThat(adapter.search(new SearchCriteria(null, null, null, true, null, 0, 20, "beauty"))
                        .items())
                .isEmpty();
        // 카테고리 열 전에 색인된 문서(카테고리 없음)는 전체 검색에만 나온다
        assertThat(search("마우스", null, null, true, null).items())
                .singleElement()
                .satisfies(p -> assertThat(p.category()).isNull());
    }

    /** 9-3 전에 만든 색인(새 필드 없음, strict)도 시작할 때 필드를 더해 새 행을 받는다 */
    @Test
    void legacyIndex_getsAddedFields() {
        RestClient es = RestClient.create("http://" + ES.getHttpHostAddress());
        es.put()
                .uri("/legacy-v1")
                .contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                .body("""
                {"aliases": {"legacy": {}}, "settings": {"index": {"max_ngram_diff": 1}, "analysis": {"tokenizer": {"n": {"type": "ngram",
                  "min_gram": 1, "max_gram": 2, "token_chars": ["letter", "digit"]}}, "analyzer": {"ngram": {"type": "custom",
                  "tokenizer": "n", "filter": ["lowercase"]}}}}, "mappings": {"dynamic": "strict", "properties": {
                  "id": {"type": "keyword"}, "name": {"type": "text", "analyzer": "ngram"}, "description": {"type": "text"},
                  "price": {"type": "long"}, "onSale": {"type": "boolean"}, "updatedAt": {"type": "date"},
                  "deleted": {"type": "boolean"}}}}
                """)
                .retrieve()
                .toBodilessEntity();
        ElasticsearchProductAdapter legacy = adapter("http://" + ES.getHttpHostAddress(), "legacy");

        assertThat(legacy.save(
                        new SearchableProduct(
                                id(6),
                                "전기포트",
                                "",
                                32_000,
                                true,
                                Instant.parse("2026-11-28T00:00:00Z"),
                                "kitchen",
                                "products/" + id(6) + "/seed.svg"),
                        1))
                .isTrue();
        refresh("legacy");
        assertThat(legacy.search(new SearchCriteria(null, null, null, true, null, 0, 20, "kitchen"))
                        .items())
                .extracting(SearchableProduct::id)
                .containsExactly(id(6));
    }

    /**
     * 별칭이 없을 때(ES 가 막 떠서 아직 모를 때 등) 쓰기는 별칭 이름의 색인을 자동으로 만들지 않고 재시도할 오류로 끝난다.
     * 만들어 버리면 별칭이 살아난 뒤 400(이미 별칭인 이름) → DLT 로 갈 수 있다
     */
    @Test
    void missingAlias_isRetriable_andDoesNotAutoCreateIndex() {
        ElasticsearchProductAdapter vanish = adapter("http://" + ES.getHttpHostAddress(), "vanish");
        assertThat(vanish.save(product(7, "사라질 색인", "", 1_000, true, "2026-11-25T00:00:00Z"), 1))
                .isTrue();
        RestClient es = RestClient.create("http://" + ES.getHttpHostAddress());
        es.delete().uri("/vanish-v1").retrieve().toBodilessEntity();

        assertThatThrownBy(() -> vanish.save(product(7, "사라질 색인", "", 2_000, true, "2026-11-25T00:00:01Z"), 2))
                .isInstanceOf(IllegalStateException.class)
                .isNotInstanceOf(ProductDocumentRejectedException.class);
        int status = es.head()
                .uri("/vanish")
                .exchange((request, response) -> response.getStatusCode().value());
        assertThat(status).isEqualTo(404);
    }

    /** 실행 중에 색인이 지워지면 그 요청은 실패하고, 다음 요청이 재시작 없이 색인을 다시 만든다 */
    @Test
    void indexDeletedWhileRunning_isRecreatedOnNextWrite() {
        ElasticsearchProductAdapter target = adapter("http://" + ES.getHttpHostAddress(), "recreate-write");
        SearchableProduct product = product(7, "다시 만들 색인", "", 1_000, true, "2026-11-25T00:00:00Z");
        target.save(product, 1);
        deleteIndex("recreate-write-v1");

        assertThatThrownBy(() -> target.save(product, 1)).isInstanceOf(IllegalStateException.class);
        assertThat(target.save(product, 1)).isTrue();
        refresh("recreate-write");
        // 매핑(ngram)도 처음과 같아 부분 검색이 된다
        assertThat(target.search(new SearchCriteria("만들", null, null, true, null, 0, 20))
                        .items())
                .extracting(SearchableProduct::id)
                .containsExactly(id(7));
    }

    @Test
    void indexDeletedWhileRunning_isRecreatedOnNextSearch() {
        ElasticsearchProductAdapter target = adapter("http://" + ES.getHttpHostAddress(), "recreate-search");
        SearchCriteria all = new SearchCriteria(null, null, null, true, null, 0, 20);
        target.save(product(7, "다시 만들 색인", "", 1_000, true, "2026-11-25T00:00:00Z"), 1);
        deleteIndex("recreate-search-v1");

        assertThatThrownBy(() -> target.search(all)).isInstanceOf(SearchStoreUnavailableException.class);
        assertThat(target.search(all).items()).isEmpty();
    }

    private static void deleteIndex(String index) {
        RestClient.create("http://" + ES.getHttpHostAddress())
                .delete()
                .uri("/" + index)
                .retrieve()
                .toBodilessEntity();
    }

    @Test
    void storeDown_isUnavailable() {
        ElasticsearchProductAdapter down = adapter("http://localhost:1", "products");

        assertThatThrownBy(() -> down.search(new SearchCriteria(null, null, null, true, null, 0, 20)))
                .isInstanceOf(SearchStoreUnavailableException.class);
    }

    // ---- 재고 필드 (ADR 0025): 상품 CDC(LSN)와 재고 이벤트(version)가 같은 문서를 쓰되 각자 자기 버전만 비교한다 ----

    private SearchPage searchIn(ElasticsearchProductAdapter target, String keyword, boolean inStockOnly) {
        return target.search(new SearchCriteria(keyword, null, null, false, null, 0, 20, null, inStockOnly));
    }

    // 재고가 상품보다 먼저 오면 재고 전용 문서가 생기지만 검색에는 안 나온다. 상품이 오면 재고를 지닌 채 나온다
    @Test
    void stockBeforeProduct_isHiddenUntilProductArrives_thenKeepsStock() {
        ElasticsearchProductAdapter stock = adapter("http://" + ES.getHttpHostAddress(), "stock-order");
        assertThat(stock.saveAvailability(id(21), true, 1)).isTrue();
        refresh("stock-order");
        assertThat(searchIn(stock, null, false).items()).isEmpty();

        assertThat(stock.save(product(21, "재고 먼저", "", 1_000, true, "2026-12-03T00:00:00Z"), 500))
                .isTrue();
        refresh("stock-order");
        SearchPage page = searchIn(stock, "재고 먼저", false);
        assertThat(page.items()).extracting(SearchableProduct::id).containsExactly(id(21));
        assertThat(page.inStock(id(21))).isTrue();

        // 상품이 바뀌어도 재고 필드는 그대로, 재고가 바뀌어도 상품 필드는 그대로
        assertThat(stock.save(product(21, "재고 먼저", "", 2_000, true, "2026-12-03T00:00:01Z"), 501))
                .isTrue();
        assertThat(stock.saveAvailability(id(21), false, 2)).isTrue();
        refresh("stock-order");
        page = searchIn(stock, "재고 먼저", false);
        assertThat(page.items())
                .singleElement()
                .satisfies(p -> assertThat(p.price()).isEqualTo(2_000));
        assertThat(page.inStock(id(21))).isFalse();
    }

    // 같은·옛 재고 version 은 건너뛴다(재전달·순서 뒤바뀜·처음 알림 다시 보내기). 상품 LSN 과는 따로 비교한다
    @Test
    void stockVersion_ignoresSameAndOlder_independentOfProductVersion() {
        ElasticsearchProductAdapter stock = adapter("http://" + ES.getHttpHostAddress(), "stock-versions");
        assertThat(stock.save(product(22, "재고 버전", "", 1_000, true, "2026-12-03T00:00:00Z"), 9_000))
                .isTrue();
        assertThat(stock.saveAvailability(id(22), false, 3)).isTrue();
        assertThat(stock.saveAvailability(id(22), false, 3)).isFalse();
        assertThat(stock.saveAvailability(id(22), true, 2)).isFalse();
        // 재고 version(작은 수)이 상품 LSN 보다 작아도 반영된다
        assertThat(stock.saveAvailability(id(22), true, 4)).isTrue();
        // 상품의 옛 LSN 은 재고 쓰기와 상관없이 막힌다
        assertThat(stock.save(product(22, "재고 버전", "", 5, true, "2026-12-03T00:00:00Z"), 8_999))
                .isFalse();
        refresh("stock-versions");

        SearchPage page = searchIn(stock, "재고 버전", false);
        assertThat(page.items())
                .singleElement()
                .satisfies(p -> assertThat(p.price()).isEqualTo(1_000));
        assertThat(page.inStock(id(22))).isTrue();
    }

    // 재고 정보가 없으면 품절이다. 품절 제외는 재고가 있는 상품만, 정렬은 그대로
    @Test
    void inStockOnly_excludesSoldOutAndUnknown() {
        ElasticsearchProductAdapter stock = adapter("http://" + ES.getHttpHostAddress(), "stock-filter");
        stock.save(product(23, "필터 재고있음", "", 3_000, true, "2026-12-03T00:00:00Z"), 1);
        stock.save(product(24, "필터 품절", "", 2_000, true, "2026-12-03T00:00:00Z"), 1);
        stock.save(product(25, "필터 모름", "", 1_000, true, "2026-12-03T00:00:00Z"), 1);
        stock.saveAvailability(id(23), true, 1);
        stock.saveAvailability(id(24), false, 1);
        refresh("stock-filter");

        SearchPage all =
                stock.search(new SearchCriteria("필터", null, null, false, SearchSort.PRICE_ASC, 0, 20, null, false));
        assertThat(all.items()).extracting(SearchableProduct::id).containsExactly(id(25), id(24), id(23));
        assertThat(all.inStockIds()).containsExactly(id(23));
        assertThat(searchIn(stock, "필터", true).items())
                .extracting(SearchableProduct::id)
                .containsExactly(id(23));
    }

    // ---- 평점 필드 (ADR 0054) ----

    // 평점이 상품보다 먼저 와도 되고, 리뷰가 없는 상품은 두 정렬 모두 맨 뒤다. 별점이 같으면 리뷰가 많은 것부터, 상품이 바뀌어도 평점은 남는다
    /** 많이 팔린 순. 판매 이벤트가 상품보다 먼저 와도 되고, 옛 version 은 건너뛴다 (ADR 0064) */
    @Test
    void salesSort_putsUnsoldLast_andKeepsSalesWhenProductChanges() {
        ElasticsearchProductAdapter target = adapter("http://" + ES.getHttpHostAddress(), "sales-sort");
        assertThat(target.saveSales(id(171), 5, 2)).isTrue();
        for (int n = 171; n <= 174; n++) {
            target.save(product(n, "컵", "", 1_000, true, "2026-12-01T00:00:00Z"), 1);
        }
        target.saveSales(id(172), 9, 1);
        target.saveRating(id(174), 5.0, 1, 1);
        refresh("sales-sort");
        assertThat(readAll(target, null, SearchSort.SALES, null)).containsExactly(id(172), id(171), id(174), id(173));

        assertThat(target.saveSales(id(171), 99, 2)).isFalse();
        assertThat(target.saveSales(id(171), 99, 1)).isFalse();
        assertThat(target.saveSales(id(172), 0, 2)).isTrue();
        target.save(product(171, "컵", "", 900, true, "2026-12-02T00:00:00Z"), 2);
        refresh("sales-sort");
        assertThat(readAll(target, null, SearchSort.SALES, null)).containsExactly(id(171), id(174), id(172), id(173));
    }

    @Test
    void ratingSorts_putUnratedLast_andKeepRatingWhenProductChanges() {
        ElasticsearchProductAdapter rated = adapter("http://" + ES.getHttpHostAddress(), "rating-sorts");
        assertThat(rated.saveRating(id(41), 4.7, 3, 1)).isTrue();
        refresh("rating-sorts");
        assertThat(sorted(rated, SearchSort.RATING)).isEmpty();
        for (long n = 41; n <= 45; n++) {
            rated.save(product(n, "평점 " + n, "", 1_000, true, "2026-12-26T00:00:00Z"), 1);
        }
        rated.saveRating(id(42), 5.0, 1, 1);
        rated.saveRating(id(43), 5.0, 2, 1);
        rated.saveRating(id(44), 4.0, 2, 1);
        rated.save(product(42, "평점 42", "", 2_000, true, "2026-12-26T00:00:01Z"), 2);
        refresh("rating-sorts");

        assertThat(sorted(rated, SearchSort.RATING)).containsExactly(id(43), id(42), id(41), id(44), id(45));
        assertThat(sorted(rated, SearchSort.REVIEWS)).containsExactly(id(41), id(43), id(44), id(42), id(45));

        // 리뷰가 모두 지워지면 별점순에서 맨 뒤 (같으면 id 순)
        assertThat(rated.saveRating(id(42), null, 0, 2)).isTrue();
        refresh("rating-sorts");
        assertThat(sorted(rated, SearchSort.RATING)).containsExactly(id(43), id(41), id(44), id(42), id(45));
    }

    @Test
    void ratingVersion_ignoresSameAndOlder_independentOfOtherVersions() {
        ElasticsearchProductAdapter rated = adapter("http://" + ES.getHttpHostAddress(), "rating-versions");
        rated.save(product(46, "평점 버전", "", 1_000, true, "2026-12-26T00:00:00Z"), 9_000);
        rated.saveAvailability(id(46), true, 7);
        assertThat(rated.saveRating(id(46), 4.0, 1, 2)).isTrue();
        assertThat(rated.saveRating(id(46), 4.0, 1, 2)).isFalse();
        assertThat(rated.saveRating(id(46), 1.0, 9, 1)).isFalse();
        refresh("rating-versions");
        assertThat(searchIn(rated, "평점", true).items())
                .singleElement()
                .satisfies(p -> assertThat(p.price()).isEqualTo(1_000));
    }

    private static List<UUID> sorted(ElasticsearchProductAdapter target, SearchSort sort) {
        return target.search(new SearchCriteria(null, null, null, true, sort, 0, 20)).items().stream()
                .map(SearchableProduct::id)
                .toList();
    }

    // 삭제 표시는 뒤에 온 재고 이벤트가 지우지 않는다. 삭제 전의 옛 상품 행도 되살리지 못한다
    @Test
    void deletedProduct_staysHidden_afterStockEvent() {
        ElasticsearchProductAdapter stock = adapter("http://" + ES.getHttpHostAddress(), "stock-deleted");
        stock.save(product(26, "삭제 재고", "", 1_000, true, "2026-12-03T00:00:00Z"), 10);
        assertThat(stock.delete(id(26), 11L)).isTrue();
        assertThat(stock.saveAvailability(id(26), true, 1)).isTrue();
        assertThat(stock.save(product(26, "삭제 재고", "", 1_000, true, "2026-12-03T00:00:00Z"), 10))
                .isFalse();
        refresh("stock-deleted");

        assertThat(searchIn(stock, "삭제", false).items()).isEmpty();
    }

    /**
     * 이 ADR 전에 외부 버전(LSN)으로 쓴 문서(product_version 없음)도 재색인 없이 그대로 검색되고, 어느 쪽 쓰기가 먼저 와도
     * ES _version(= LSN)을 상품 버전으로 옮겨 적고 비교한다. 옛 삭제 표시(가장 큰 버전)도 그대로 막는다
     */
    @Test
    void legacyExternalVersionDocs_keepOrderingAfterMigration() {
        RestClient es = RestClient.create("http://" + ES.getHttpHostAddress());
        es.put()
                .uri("/legacy13-v1")
                .contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                .body("""
                {"aliases": {"legacy13": {}}, "settings": {"index": {"max_ngram_diff": 1}, "analysis": {"tokenizer": {"n": {"type": "ngram",
                  "min_gram": 1, "max_gram": 2, "token_chars": ["letter", "digit"]}}, "analyzer": {"ngram": {"type": "custom",
                  "tokenizer": "n", "filter": ["lowercase"]}}}}, "mappings": {"dynamic": "strict", "properties": {
                  "id": {"type": "keyword"}, "name": {"type": "text", "analyzer": "ngram"}, "description": {"type": "text"},
                  "price": {"type": "long"}, "onSale": {"type": "boolean"}, "updatedAt": {"type": "date"},
                  "category": {"type": "keyword"}, "imageKey": {"type": "keyword", "index": false},
                  "deleted": {"type": "boolean"}}}}
                """)
                .retrieve()
                .toBodilessEntity();
        legacyPut(
                es,
                "legacy13",
                31,
                "{\"id\":\"" + id(31) + "\",\"name\":\"옛 재고먼저\",\"description\":\"\",\"price\":1000,"
                        + "\"onSale\":true,\"updatedAt\":\"2026-11-25T00:00:00Z\"}",
                100);
        legacyPut(
                es,
                "legacy13",
                32,
                "{\"id\":\"" + id(32) + "\",\"name\":\"옛 상품먼저\",\"description\":\"\",\"price\":1000,"
                        + "\"onSale\":true,\"updatedAt\":\"2026-11-25T00:00:00Z\"}",
                100);
        legacyPut(es, "legacy13", 33, "{\"id\":\"" + id(33) + "\",\"deleted\":true}", DELETED_FOREVER);
        ElasticsearchProductAdapter legacy = adapter("http://" + ES.getHttpHostAddress(), "legacy13");
        refresh("legacy13");

        // 쓰기 전에도 옛 문서는 검색된다(product_version 유무로 거르지 않음). 재고 정보가 없어 품절
        SearchPage before = searchIn(legacy, "옛", false);
        assertThat(before.items()).extracting(SearchableProduct::id).containsExactlyInAnyOrder(id(31), id(32));
        assertThat(before.inStockIds()).isEmpty();

        // 재고가 먼저: _version 100 을 상품 버전으로 옮겨 적은 뒤 → 옛 LSN 99 는 막고 101 은 반영
        assertThat(legacy.saveAvailability(id(31), true, 1)).isTrue();
        assertThat(legacy.save(product(31, "옛 재고먼저", "", 5, true, "2026-11-25T00:00:00Z"), 99))
                .isFalse();
        assertThat(legacy.save(product(31, "옛 재고먼저", "", 2_000, true, "2026-11-25T00:00:01Z"), 101))
                .isTrue();
        // 상품이 먼저: 같은 LSN 은 막고 큰 LSN 은 반영
        assertThat(legacy.save(product(32, "옛 상품먼저", "", 5, true, "2026-11-25T00:00:00Z"), 100))
                .isFalse();
        assertThat(legacy.save(product(32, "옛 상품먼저", "", 3_000, true, "2026-11-25T00:00:01Z"), 150))
                .isTrue();
        // 옛 삭제 표시: 재고 이벤트가 와도 그대로, 상품 행은 영구히 막힌다
        assertThat(legacy.saveAvailability(id(33), true, 1)).isTrue();
        assertThat(legacy.save(product(33, "옛 삭제", "", 1, true, "2026-11-25T00:00:00Z"), 999_999_999L))
                .isFalse();
        refresh("legacy13");

        SearchPage after = searchIn(legacy, "옛", false);
        assertThat(after.items())
                .extracting(SearchableProduct::id, SearchableProduct::price)
                .containsExactlyInAnyOrder(
                        org.assertj.core.groups.Tuple.tuple(id(31), 2_000L),
                        org.assertj.core.groups.Tuple.tuple(id(32), 3_000L));
        assertThat(after.inStockIds()).containsExactly(id(31));
    }

    private static final long DELETED_FOREVER = ElasticsearchProductAdapter.DELETED_FOREVER_VERSION;

    private static void legacyPut(RestClient es, String index, long n, String doc, long version) {
        es.put()
                .uri("/" + index + "/_doc/" + id(n) + "?version=" + version + "&version_type=external")
                .contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                .body(doc)
                .retrieve()
                .toBodilessEntity();
    }
}
