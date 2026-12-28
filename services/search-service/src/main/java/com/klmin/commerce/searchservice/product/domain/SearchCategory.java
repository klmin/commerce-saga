package com.klmin.commerce.searchservice.product.domain;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * 검색어로 찾는 카테고리 이름 (ADR 0063). 원본은 product-service 의 {@code categories}(마이그레이션으로만 바뀌는 고정 목록, ADR 0021)라
 * 거기서 바꾸면 여기도 바꾼다. "기타"는 넣지 않는다: 악기를 찾는 말일 수 있고 상품을 좁히지도 못한다
 */
public enum SearchCategory {
    DIGITAL("디지털"),
    APPLIANCE("가전"),
    KITCHEN("주방"),
    LIVING("생활"),
    FASHION("패션"),
    BEAUTY("뷰티"),
    SPORTS("스포츠", "레저");

    private static final Pattern NOT_LETTER_OR_DIGIT = Pattern.compile("[^\\p{L}\\p{N}]+");

    private final List<String> names;

    SearchCategory(String... names) {
        this.names = List.of(names);
    }

    public String code() {
        return name().toLowerCase(Locale.ROOT);
    }

    /** 검색어의 단어 하나가 이름인 카테고리의 코드. "스포츠·레저"처럼 기호로 이은 말은 모두 같은 카테고리의 이름이어야 한다 */
    public static List<String> codesNamed(String word) {
        List<String> parts = NOT_LETTER_OR_DIGIT
                .splitAsStream(word)
                .filter(part -> !part.isEmpty())
                .toList();
        if (parts.isEmpty()) {
            return List.of();
        }
        return Arrays.stream(values())
                .filter(category -> category.names.containsAll(parts))
                .map(SearchCategory::code)
                .toList();
    }
}
