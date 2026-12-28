package com.klmin.commerce.searchservice.product.adapter.out.elasticsearch;

import com.klmin.commerce.searchservice.common.error.DomainValidationException;
import com.klmin.commerce.searchservice.product.domain.SearchSort;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * 이어 읽기 cursor = 마지막 상품의 정렬 값 ({@code search_after}, ADR 0060). 밖에는 뜻을 알 수 없는 문자열로만 나간다.
 * 정렬 이름을 함께 넣어, 정렬을 바꾸고 옛 cursor 를 보내면 엉뚱한 자리 대신 400 으로 알린다
 */
final class SearchAfterCursor {

    private static final int MAX_LENGTH = 500;

    private SearchAfterCursor() {}

    /** @param sortValues ES 가 돌려준 {@code hit.sort} 그대로 */
    static String encode(JsonMapper json, SearchSort sort, JsonNode sortValues) {
        String body = sort.name() + ":" + json.writeValueAsString(sortValues);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(body.getBytes(StandardCharsets.UTF_8));
    }

    static JsonNode decode(JsonMapper json, SearchSort sort, String cursor) {
        if (cursor.length() > MAX_LENGTH) {
            throw invalid();
        }
        try {
            String body = new String(Base64.getUrlDecoder().decode(cursor), StandardCharsets.UTF_8);
            String prefix = sort.name() + ":";
            if (!body.startsWith(prefix)) {
                throw invalid();
            }
            JsonNode values = json.readTree(body.substring(prefix.length()));
            if (!values.isArray()) {
                throw invalid();
            }
            return values;
        } catch (IllegalArgumentException | JacksonException e) {
            throw invalid();
        }
    }

    static DomainValidationException invalid() {
        return new DomainValidationException("cursor 가 올바르지 않습니다. 처음부터 다시 조회해 주세요");
    }
}
