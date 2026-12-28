package com.klmin.commerce.searchservice.product.domain;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class SearchCategoryTest {

    @ParameterizedTest
    @CsvSource({"디지털,digital", "레저,sports", "스포츠·레저,sports", "스포츠·디지털,", "디지,", "기타,", "·,"})
    void findsCodeByWholeName(String word, String code) {
        assertThat(SearchCategory.codesNamed(word))
                .isEqualTo(code == null ? java.util.List.of() : java.util.List.of(code));
    }
}
