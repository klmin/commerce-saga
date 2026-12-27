package com.klmin.commerce.productservice.product.adapter.out.storage;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.regex.MatchResult;
import java.util.regex.Pattern;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;

class SeedImagesTest {

    @Test
    @DisplayName("V10 시드 상품이 가리키는 사진이 모두 있다")
    void everySeededProductHasPhoto() throws IOException {
        String sql = new ClassPathResource("db/migration/V10__seed_more_products.sql")
                .getContentAsString(StandardCharsets.UTF_8);
        var ids = Pattern.compile("'products/([0-9a-f-]{36})/seed\\.jpg'")
                .matcher(sql)
                .results()
                .map((MatchResult m) -> m.group(1))
                .toList();

        assertThat(ids).hasSize(30).doesNotHaveDuplicates();
        assertThat(ids).allMatch(id -> new ClassPathResource("seed-images/" + id + ".jpg").exists());
    }
}
