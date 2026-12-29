package com.klmin.commerce.searchservice.product.adapter.out.elasticsearch;

import com.klmin.commerce.searchservice.product.application.ProductDocumentRejectedException;
import com.klmin.commerce.searchservice.product.application.SearchStoreUnavailableException;
import com.klmin.commerce.searchservice.product.application.port.out.ProductIndexPort;
import com.klmin.commerce.searchservice.product.application.port.out.ProductRatingIndexPort;
import com.klmin.commerce.searchservice.product.application.port.out.ProductSalesIndexPort;
import com.klmin.commerce.searchservice.product.application.port.out.ProductSearchPort;
import com.klmin.commerce.searchservice.product.application.port.out.StockAvailabilityIndexPort;
import com.klmin.commerce.searchservice.product.domain.SearchCategory;
import com.klmin.commerce.searchservice.product.domain.SearchCriteria;
import com.klmin.commerce.searchservice.product.domain.SearchPage;
import com.klmin.commerce.searchservice.product.domain.SearchableProduct;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Elasticsearch 색인·검색 (ADR 0010). 공식 Java 클라이언트 대신 REST 를 직접 부른다: 쓰는 API 가 문서 쓰기·삭제·검색·
 * 색인 만들기뿐이고, OpenSearch 로 바꿀 때 클라이언트를 바꾸지 않아도 된다.
 * <ul>
 *   <li>문서 id = 상품 id(UUID 문자열). 원본이 넷이라(상품 CDC 의 LSN, 재고·평점·판매 이벤트의 version) 문서 하나의 외부 버전으로는
 *       순서를 지킬 수 없다. 그래서 쓰기는 모두 스크립트 업데이트({@code _update} + painless + upsert)이고, 각자 자기 버전
 *       필드({@code product_version}·{@code stock_version}·{@code rating_version}·{@code sales_version})만 비교한다. 저장된 버전 이하면 {@code noop} → 건너뜀
 *       (재전달·순서 뒤바뀜이 색인을 되돌리지 못한다, ADR 0025)</li>
 *   <li>이전에 외부 버전으로 쓴 문서는 ES {@code _version} 이 곧 LSN 이다. {@code product_version} 이 없고 상품 필드나
 *       삭제 표시가 있는 문서(옛 문서)만 처음 쓸 때 {@code _version} 을 {@code product_version} 으로 옮겨 적는다</li>
 *   <li>검색에는 상품 필드({@code name})가 있고 삭제 표시가 없는 문서만 나온다(재고 이벤트가 먼저 만든 재고 전용 문서는 빠짐).
 *       재고 정보({@code in_stock})가 없으면 품절로 본다</li>
 *   <li>별칭 {@code products} 가 없으면 {@code products-v1} 을 만들고 별칭을 건다(처음 한 번, 여러 인스턴스가 겹쳐도 됨). 쓰기는 {@code require_alias=true} 라
 *       별칭이 없을 때 색인을 자동으로 만들지 않는다(재시도)</li>
 *   <li>연결 실패·5xx 는 예외 그대로(색인은 리스너가 제자리 재시도) 또는 {@link SearchStoreUnavailableException}(검색 503).
 *       문서 거절(400)은 {@link ProductDocumentRejectedException} → DLT</li>
 * </ul>
 */
@Component
@EnableConfigurationProperties(ElasticsearchProperties.class)
class ElasticsearchProductAdapter
        implements ProductIndexPort,
                StockAvailabilityIndexPort,
                ProductRatingIndexPort,
                ProductSalesIndexPort,
                ProductSearchPort {

    private static final Logger log = LoggerFactory.getLogger(ElasticsearchProductAdapter.class);

    // 한글 상품명 부분 검색: 1~2글자 ngram (형태소 분석 nori 는 플러그인 이미지가 필요해 쓰지 않음, ADR 0010)
    private static final String INDEX_DEFINITION = """
            {
              "settings": {
                "index": { "number_of_shards": 1, "number_of_replicas": 0, "max_ngram_diff": 1 },
                "analysis": {
                  "tokenizer": {
                    "ngram_1_2": { "type": "ngram", "min_gram": 1, "max_gram": 2, "token_chars": ["letter", "digit"] }
                  },
                  "analyzer": {
                    "ngram": { "type": "custom", "tokenizer": "ngram_1_2", "filter": ["lowercase"] }
                  }
                }
              },
              "mappings": {
                "dynamic": "strict",
                "properties": {
                  "id": { "type": "keyword" },
                  "name": { "type": "text", "analyzer": "ngram", "fields": { "keyword": { "type": "keyword" } } },
                  "name_compact": { "type": "text", "analyzer": "ngram" },
                  "description": { "type": "text", "analyzer": "ngram" },
                  "price": { "type": "long" },
                  "onSale": { "type": "boolean" },
                  "updatedAt": { "type": "date" },
                  "category": { "type": "keyword" },
                  "imageKey": { "type": "keyword", "index": false },
                  "deleted": { "type": "boolean" },
                  "product_version": { "type": "long", "index": false },
                  "in_stock": { "type": "boolean" },
                  "stock_version": { "type": "long", "index": false },
                  "rating_score": { "type": "double" },
                  "rating_count": { "type": "long" },
                  "rating_version": { "type": "long", "index": false },
                  "sold_count": { "type": "long" },
                  "sales_version": { "type": "long", "index": false }
                }
              }
            }
            """;

    /**
     * 나중에 더한 필드: 후속 9-3 (ADR 0021), 후속 13-2 (ADR 0025), 평점 (ADR 0054), 붙여 쓴 이름 (ADR 0062), 판매 수량 (ADR 0064). 필드 추가는 기존 색인에 바로 된다
     * ({@code PUT _mapping}, 같은 정의면 그대로 성공). 이 필드 전에 만든 색인도 시작할 때 한 번 더한다
     */
    private static final String ADDED_FIELDS = """
            {
              "properties": {
                "name_compact": { "type": "text", "analyzer": "ngram" },
                "category": { "type": "keyword" },
                "imageKey": { "type": "keyword", "index": false },
                "product_version": { "type": "long", "index": false },
                "in_stock": { "type": "boolean" },
                "stock_version": { "type": "long", "index": false },
                "rating_score": { "type": "double" },
                "rating_count": { "type": "long" },
                "rating_version": { "type": "long", "index": false },
                "sold_count": { "type": "long" },
                "sales_version": { "type": "long", "index": false }
              }
            }
            """;

    /** 상품 필드 (재고 필드와 버전 필드는 빼고). 삭제 표시 때 지운다 */
    private static final List<String> PRODUCT_FIELDS =
            List.of("name", "name_compact", "description", "price", "onSale", "updatedAt", "category", "imageKey");

    /**
     * 옛 문서(외부 버전으로 쓴 문서: product_version 이 없고 상품 필드나 삭제 표시가 있음)면 지금 _version(= 그 문서의 LSN)을
     * product_version 으로 옮겨 적는다. 재고 전용 문서는 옮기지 않는다(그 _version 은 재고 쓰기로 오른 내부 값)
     */
    private static final String MIGRATE_LEGACY = """
            if (s.product_version == null && (s.containsKey('name') || s.containsKey('deleted'))) {
              s.product_version = ctx['_version'];
            }
            """;

    /** 상품 CDC: product_version 보다 클 때만 상품 필드를 바꾼다. 재고 필드는 건드리지 않는다 */
    private static final String PRODUCT_SCRIPT = "def s = ctx._source;\n" + MIGRATE_LEGACY + """
            if (s.product_version != null && s.product_version >= params.version) { ctx.op = 'noop'; return; }
            s.remove('deleted');
            for (def e : params.doc.entrySet()) { s[e.getKey()] = e.getValue(); }
            s.product_version = params.version;
            """;

    /** 상품 삭제(tombstone): 상품 필드를 지우고 삭제 표시. 재고 필드는 남긴다(뒤에 온 재고 이벤트도 삭제 표시를 지우지 않음) */
    private static final String DELETE_SCRIPT = "def s = ctx._source;\n" + MIGRATE_LEGACY + """
            if (s.product_version != null && s.product_version >= params.version) { ctx.op = 'noop'; return; }
            for (def f : params.productFields) { s.remove(f); }
            s.id = params.id;
            s.deleted = true;
            s.product_version = params.version;
            """;

    /** 재고 이벤트: stock_version 보다 클 때만 in_stock 을 바꾼다. 상품 필드는 건드리지 않는다. 문서가 없으면 재고 전용 문서를 만든다 */
    private static final String STOCK_SCRIPT = "def s = ctx._source;\n" + """
            if (s.stock_version != null && s.stock_version >= params.version) { ctx.op = 'noop'; return; }
            """ + MIGRATE_LEGACY + """
            s.id = params.id;
            s.in_stock = params.inStock;
            s.stock_version = params.version;
            """;

    /** 이름에서 글자와 숫자만 남긴 것. 검색어도 같게 바꿔 띄어쓰기·기호가 달라도 찾는다 (ADR 0062) */
    private static final Pattern NOT_LETTER_OR_DIGIT = Pattern.compile("[^\\p{L}\\p{N}]+");

    /**
     * name_compact 가 생기기 전에 색인한 상품을 채운다. product_version 이 없는 옛 문서는 빼 둔다: 쓰면 _version 이 올라
     * {@link #MIGRATE_LEGACY} 가 옮겨 적을 LSN 을 잃는다. 그 문서는 다음 상품 변경 때 채워지고 그때까지도 name 으로는 찾힌다
     */
    private static final String FILL_NAME_COMPACT = """
            {
              "query": { "bool": {
                "filter": [ { "exists": { "field": "name" } }, { "exists": { "field": "product_version" } } ],
                "must_not": [ { "exists": { "field": "name_compact" } } ]
              } },
              "script": {
                "lang": "painless",
                "source": "ctx._source.name_compact = /[^\\\\p{L}\\\\p{N}]+/.matcher(ctx._source.name).replaceAll('')"
              }
            }
            """;

    /** 평점 이벤트: rating_version 보다 클 때만 평점 필드를 바꾼다. 리뷰가 없어지면 평균을 지워 별점순에서 맨 뒤로 보낸다 */
    private static final String RATING_SCRIPT = "def s = ctx._source;\n" + """
            if (s.rating_version != null && s.rating_version >= params.version) { ctx.op = 'noop'; return; }
            """ + MIGRATE_LEGACY + """
            s.id = params.id;
            if (params.average == null) { s.remove('rating_score'); } else { s.rating_score = params.average; }
            s.rating_count = params.count;
            s.rating_version = params.version;
            """;

    /** 판매 이벤트: sales_version 보다 클 때만 판매 수량을 바꾼다 */
    private static final String SALES_SCRIPT = "def s = ctx._source;\n" + """
            if (s.sales_version != null && s.sales_version >= params.version) { ctx.op = 'noop'; return; }
            """ + MIGRATE_LEGACY + """
            s.id = params.id;
            s.sold_count = params.quantity;
            s.sales_version = params.version;
            """;

    /** 상품·재고·평점·판매 쓰기가 같은 문서에 겹칠 때 ES 가 다시 시도하는 횟수 (스크립트를 새 문서로 다시 돌린다) */
    private static final int RETRY_ON_CONFLICT = 5;

    /** 버전 없는 tombstone 의 삭제 표시 버전. LSN 이 닿지 않는 큰 값(ES 외부 버전 상한 아래) */
    static final long DELETED_FOREVER_VERSION = 9_000_000_000_000_000_000L;

    private final RestClient client;
    private final JsonMapper json;
    private final String alias;
    private volatile boolean indexReady;

    ElasticsearchProductAdapter(RestClient.Builder builder, ElasticsearchProperties properties, JsonMapper json) {
        HttpClient httpClient = HttpClient.newBuilder()
                .connectTimeout(properties.connectTimeout())
                .build();
        JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory(httpClient);
        requestFactory.setReadTimeout(properties.readTimeout());
        this.client = builder.clone()
                .baseUrl(properties.uri())
                .requestFactory(requestFactory)
                .build();
        this.json = json;
        this.alias = properties.index();
    }

    @Override
    public boolean save(SearchableProduct product, long version) {
        Map<String, Object> doc = new LinkedHashMap<>();
        doc.put("id", product.id().toString());
        doc.put("name", product.name());
        doc.put("name_compact", compact(product.name()));
        doc.put("description", product.description());
        doc.put("price", product.price());
        doc.put("onSale", product.onSale());
        doc.put("updatedAt", product.updatedAt().toString());
        doc.put("category", product.category());
        doc.put("imageKey", product.imageKey());
        return update("색인", product.id(), PRODUCT_SCRIPT, Map.of("version", version, "doc", doc));
    }

    /**
     * 문서를 지우지 않고 삭제 표시 문서로 바꾼다(검색에서 제외). ES 가 지운 문서의 버전은 {@code index.gc_deletes} 동안만
     * 기억하므로, 진짜로 지우면 그 뒤에 재처리된 옛 행(DLT 재처리 등)이 새 문서로 들어와 지운 상품이 되살아난다.
     * 표시 문서는 product_version 을 계속 들고 있어 옛 행을 막는다. 버전 없는 tombstone 은 가장 큰 버전으로 표시해 영구히 막는다
     * (상품 id 는 다시 쓰이지 않는다)
     */
    @Override
    public boolean delete(UUID productId, Long version) {
        long markerVersion = version == null ? DELETED_FOREVER_VERSION : version;
        return update(
                "삭제",
                productId,
                DELETE_SCRIPT,
                Map.of("version", markerVersion, "id", productId.toString(), "productFields", PRODUCT_FIELDS));
    }

    @Override
    public boolean saveAvailability(UUID productId, boolean inStock, long version) {
        return update(
                "재고 반영",
                productId,
                STOCK_SCRIPT,
                Map.of("version", version, "id", productId.toString(), "inStock", inStock));
    }

    @Override
    public boolean saveRating(UUID productId, Double average, long count, long version) {
        Map<String, Object> params = new HashMap<>();
        params.put("version", version);
        params.put("id", productId.toString());
        params.put("average", average);
        params.put("count", count);
        return update("평점 반영", productId, RATING_SCRIPT, params);
    }

    @Override
    public boolean saveSales(UUID productId, long quantity, long version) {
        return update(
                "판매 수량 반영",
                productId,
                SALES_SCRIPT,
                Map.of("version", version, "id", productId.toString(), "quantity", quantity));
    }

    /**
     * 스크립트 업데이트. 문서가 없으면 빈 문서에서 스크립트를 돌려 만든다(scripted_upsert).
     * <p>
     * {@code require_alias=true}: 별칭이 없으면 색인을 자동으로 만들지 않고 404(재시도)로 끝낸다. 붙이지 않으면 ES 가 막 떠서
     * 별칭을 아직 모를 때 별칭 이름의 색인을 만들려다, 별칭이 살아난 뒤 "이미 별칭인 이름"으로 400 을 돌려줘 그 변경이 DLT 로 갈 수
     * 있고, 매핑 없는 색인이 생길 수도 있다
     *
     * @return 바꿨으면 true, 버전이 같거나 옛 것이라 스크립트가 건너뛰었으면(noop) false
     */
    private boolean update(String what, UUID productId, String script, Map<String, Object> params) {
        ensureIndex();
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("scripted_upsert", true);
        body.put("script", Map.of("lang", "painless", "source", script, "params", params));
        body.put("upsert", Map.of());
        Response response = call(
                HttpMethod.POST,
                "/" + alias + "/_update/" + productId + "?retry_on_conflict=" + RETRY_ON_CONFLICT
                        + "&require_alias=true",
                body);
        if (response.status == 200 || response.status == 201) {
            return !"noop".equals(json.readTree(response.body).path("result").asString());
        }
        forgetIndexIfMissing(response);
        throw unexpected(what, response, productId);
    }

    @Override
    public SearchPage search(SearchCriteria criteria) {
        try {
            ensureIndex();
            Response response = call(HttpMethod.POST, "/" + alias + "/_search", searchBody(criteria));
            // 조건은 모두 검사한 값이라, cursor 가 있을 때의 400 은 손댄 cursor(값의 수·타입이 다름)다
            if (response.status == 400 && criteria.cursor() != null) {
                throw SearchAfterCursor.invalid();
            }
            forgetIndexIfMissing(response);
            if (response.status != 200) {
                throw new SearchStoreUnavailableException("search returned " + response.status, null);
            }
            JsonNode hits = json.readTree(response.body).path("hits");
            List<SearchableProduct> items = new ArrayList<>();
            Set<UUID> inStock = new HashSet<>();
            JsonNode found = hits.path("hits");
            // 하나 더 읽어 온 상품은 다음 쪽이 있다는 표시로만 쓴다
            boolean hasNext = found.size() > criteria.size();
            int count = hasNext ? criteria.size() : found.size();
            for (int i = 0; i < count; i++) {
                JsonNode hit = found.path(i);
                JsonNode s = hit.path("_source");
                UUID id = UUID.fromString(s.path("id").asString());
                items.add(new SearchableProduct(
                        id,
                        s.path("name").asString(),
                        s.path("description").asString(),
                        s.path("price").longValue(),
                        s.path("onSale").booleanValue(),
                        Instant.parse(s.path("updatedAt").asString()),
                        textOrNull(s, "category"),
                        textOrNull(s, "imageKey")));
                // 재고 정보가 없으면 품절 (ADR 0025)
                if (s.path("in_stock").asBoolean(false)) {
                    inStock.add(id);
                }
            }
            String nextCursor = hasNext
                    ? SearchAfterCursor.encode(
                            json, criteria.sort(), found.path(count - 1).path("sort"))
                    : null;
            return new SearchPage(items, hits.path("total").path("value").longValue(), inStock, nextCursor);
        } catch (RestClientException | IllegalStateException | JacksonException e) {
            throw new SearchStoreUnavailableException("검색 저장소 응답 없음", e);
        }
    }

    private Map<String, Object> searchBody(SearchCriteria c) {
        List<Object> must = new ArrayList<>();
        if (c.keyword() != null) {
            must.add(relevance(c.keyword()));
        }
        List<Object> filter = new ArrayList<>();
        // 삭제 표시 문서(tombstone)는 늘 뺀다
        filter.add(Map.of("bool", Map.of("must_not", List.of(Map.of("term", Map.of("deleted", true))))));
        // 재고 이벤트가 상품보다 먼저 만든 재고 전용 문서(상품 필드 없음)도 뺀다 (ADR 0025)
        filter.add(Map.of("exists", Map.of("field", "name")));
        if (c.onSaleOnly()) {
            filter.add(Map.of("term", Map.of("onSale", true)));
        }
        if (c.inStockOnly()) {
            filter.add(Map.of("term", Map.of("in_stock", true)));
        }
        if (c.category() != null) {
            filter.add(Map.of("term", Map.of("category", c.category())));
        }
        if (c.minPrice() != null || c.maxPrice() != null) {
            Map<String, Object> range = new LinkedHashMap<>();
            if (c.minPrice() != null) {
                range.put("gte", c.minPrice());
            }
            if (c.maxPrice() != null) {
                range.put("lte", c.maxPrice());
            }
            filter.add(Map.of("range", Map.of("price", range)));
        }
        Map<String, Object> bool = new LinkedHashMap<>();
        bool.put("must", must.isEmpty() ? List.of(Map.of("match_all", Map.of())) : must);
        bool.put("filter", filter);

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("query", Map.of("bool", bool));
        body.put(
                "sort",
                switch (c.sort()) {
                    case RELEVANCE -> List.of(Map.of("_score", "desc"), Map.of("id", "asc"));
                    case PRICE_ASC -> List.of(Map.of("price", "asc"), Map.of("id", "asc"));
                    case PRICE_DESC -> List.of(Map.of("price", "desc"), Map.of("id", "asc"));
                    // 상품 id 는 UUIDv7 이라 id 순이 등록한 순서다 (ADR 0062)
                    case NEWEST -> List.of(Map.of("id", "desc"));
                    case RATING ->
                        List.of(missingLast("rating_score"), missingLast("rating_count"), Map.of("id", "asc"));
                    case REVIEWS ->
                        List.of(missingLast("rating_count"), missingLast("rating_score"), Map.of("id", "asc"));
                    case SALES -> List.of(missingLast("sold_count"), missingLast("rating_count"), Map.of("id", "asc"));
                });
        // 다음 쪽이 있는지 알려고 하나 더 읽는다. page 로 읽을 때는 ES 의 창(from + size) 안에서만
        if (c.cursor() != null) {
            body.put("search_after", SearchAfterCursor.decode(json, c.sort(), c.cursor()));
            body.put("size", c.size() + 1);
        } else {
            body.put("from", c.from());
            body.put("size", Math.min(c.size() + 1, SearchCriteria.MAX_WINDOW - c.from()));
        }
        body.put("track_total_hits", true);
        return body;
    }

    /**
     * 관련도: 이름에 검색어가 그대로 이어져 있으면(띄어쓰기·기호는 달라도 된다) 3, 이름에 모든 글자 조각이 있으면 2,
     * 단어마다 이름이나 카테고리에 있으면 1 을 더한다. 설명은 찾지 않는다 (ADR 0063).
     * ES 기본 점수(BM25)는 다른 문서를 쓰기만 해도 조금씩 바뀌어, 이어 읽을 때 같은 점수의 상품을 통째로 건너뛸 수 있다.
     * 문서 자신만 보고 정하는 점수라 다른 상품이 바뀌어도 그대로다 (ADR 0060)
     */
    private static Map<String, Object> relevance(String keyword) {
        List<Object> inOrder = List.of(
                Map.of("match_phrase", Map.of("name", keyword)),
                Map.of("match_phrase", Map.of("name_compact", compact(keyword))));
        List<Object> everyWord = Arrays.stream(keyword.split("\\s+"))
                .<Object>map(word -> anyOf(List.of(
                        nameHasAllGrams(word), Map.of("terms", Map.of("category", SearchCategory.codesNamed(word))))))
                .toList();
        return anyOf(List.of(
                constantScore(3, anyOf(inOrder)),
                constantScore(2, nameHasAllGrams(keyword)),
                constantScore(1, Map.of("bool", Map.of("filter", everyWord)))));
    }

    private static Map<String, Object> anyOf(List<Object> queries) {
        return Map.of("bool", Map.of("should", queries, "minimum_should_match", 1));
    }

    private static Map<String, Object> nameHasAllGrams(String text) {
        return Map.of("match", Map.of("name", Map.of("query", text, "operator", "and")));
    }

    private static String compact(String text) {
        return NOT_LETTER_OR_DIGIT.matcher(text).replaceAll("");
    }

    private static Map<String, Object> constantScore(int score, Map<String, Object> query) {
        return Map.of("constant_score", Map.of("filter", query, "boost", score));
    }

    /**
     * 큰 값부터. 리뷰나 판매가 없는 상품은 0 으로 보아 맨 뒤 (ADR 0054). {@code _last} 를 쓰지 않는 것은 그 정렬 값이 JSON 숫자가 아닌
     * 무한대라 cursor 로 되돌려 보내기 어려워서다. 별점은 1점부터라 0 과 겹치지 않는다
     */
    private static Map<String, Object> missingLast(String field) {
        return Map.of(field, Map.of("order", "desc", "missing", 0));
    }

    /** 별칭이 없으면 {@code <별칭>-v1} 을 만들고 별칭을 건다. 이미 있으면(다른 인스턴스가 만듦) 그대로 쓰고, 나중에 더한 필드를 매핑에 넣는다(멱등) */
    private void ensureIndex() {
        if (indexReady) {
            return;
        }
        synchronized (this) {
            if (indexReady) {
                return;
            }
            Response alias = call(HttpMethod.HEAD, "/_alias/" + this.alias, null);
            if (alias.status == 404) {
                Map<String, Object> definition = new LinkedHashMap<>(json.readValue(INDEX_DEFINITION, Map.class));
                definition.put("aliases", Map.of(this.alias, Map.of()));
                Response created = call(HttpMethod.PUT, "/" + this.alias + "-v1", definition);
                if (created.status != 200 && !created.body.contains("resource_already_exists_exception")) {
                    throw new IllegalStateException("검색 색인을 만들지 못함: " + created.status + " " + created.body);
                }
                log.info("검색 색인 {}-v1 과 별칭 {} 를 만듦", this.alias, this.alias);
            } else if (alias.status != 200) {
                throw new IllegalStateException("검색 색인 별칭 확인 실패: " + alias.status);
            }
            Response mapping =
                    call(HttpMethod.PUT, "/" + this.alias + "/_mapping", json.readValue(ADDED_FIELDS, Map.class));
            if (mapping.status != 200) {
                throw new IllegalStateException("검색 색인 필드 추가 실패: " + mapping.status + " " + mapping.body);
            }
            if (alias.status == 200) {
                fillNameCompact();
            }
            indexReady = true;
        }
    }

    /**
     * 실행 중에 색인이 지워졌으면(404) 다음 요청이 {@link #ensureIndex} 로 다시 만들게 한다. 이번 요청은 그대로 실패한다(색인은 재시도, 검색은 503).
     * 새 색인은 비어 있어 내용은 {@code scripts/resend-*.sh} 로 다시 보내야 한다
     */
    private void forgetIndexIfMissing(Response response) {
        if (response.status == 404 && indexReady) {
            indexReady = false;
            log.warn("검색 색인 {} 이 없어 다음 요청에서 다시 만든다. 내용은 scripts/resend-*.sh 로 다시 보낸다: {}", alias, response.body);
        }
    }

    /** 끝나기를 기다리지 않는다(상품이 많으면 오래 걸린다). 못 채워도 검색은 되므로 로그만 남기고, 다음에 뜰 때 다시 채운다 */
    private void fillNameCompact() {
        Response started = call(
                HttpMethod.POST,
                "/" + alias + "/_update_by_query?conflicts=proceed&refresh=true&wait_for_completion=false",
                json.readValue(FILL_NAME_COMPACT, Map.class));
        if (started.status != 200) {
            log.warn("name_compact 채우기를 시작하지 못함: {} {}", started.status, started.body);
        }
    }

    private static String textOrNull(JsonNode source, String field) {
        JsonNode node = source.get(field);
        return node == null || node.isNull() ? null : node.asString();
    }

    private Response call(HttpMethod method, String uri, Object body) {
        RestClient.RequestBodySpec spec = client.method(method).uri(uri);
        if (body != null) {
            spec.contentType(MediaType.APPLICATION_JSON).body(body);
        }
        // 본문을 읽다 끊기면(IOException) 그대로 던진다 → RestClient 가 통신 오류(ResourceAccessException)로 바꾼다
        return spec.exchange((request, response) -> new Response(
                response.getStatusCode().value(),
                new String(response.getBody().readAllBytes(), StandardCharsets.UTF_8)));
    }

    private RuntimeException unexpected(String what, Response response, UUID productId) {
        if (response.status == 400) {
            return new ProductDocumentRejectedException(
                    "검색 저장소가 " + what + "을 거절함 (productId=" + productId + "): " + response.body);
        }
        // 5xx 등: 일시 장애로 보고 리스너가 재시도한다
        return new IllegalStateException("검색 저장소 " + what + " 실패 (productId=" + productId + "): " + response.status);
    }

    private record Response(int status, String body) {}
}
