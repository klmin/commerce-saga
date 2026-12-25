package com.klmin.commerce.productservice.product.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.klmin.commerce.productservice.common.error.DomainValidationException;
import java.util.List;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;

class ProductDetailTest {

    private static List<ProductSpec> specs(int count) {
        return IntStream.range(0, count)
                .mapToObj(i -> new ProductSpec("항목" + i, "값"))
                .toList();
    }

    @Test
    void 앞뒤_공백을_다듬고_줄바꿈은_하나로_맞춘다() {
        ProductDetail detail = new ProductDetail("  첫 줄\r\n\r\n둘째 줄 ", List.of(new ProductSpec(" 소재 ", " 면 100% ")));

        assertThat(detail.body()).isEqualTo("첫 줄\n\n둘째 줄");
        assertThat(detail.specs()).containsExactly(new ProductSpec("소재", "면 100%"));
        assertThat(new ProductDetail(null, null)).isEqualTo(ProductDetail.EMPTY);
    }

    @Test
    void 길이와_개수의_한계() {
        assertThatCode(() -> new ProductDetail("가".repeat(2_000), specs(20))).doesNotThrowAnyException();
        assertThatThrownBy(() -> new ProductDetail("가".repeat(2_001), List.of()))
                .isInstanceOf(DomainValidationException.class);
        assertThatThrownBy(() -> new ProductDetail("", specs(21))).isInstanceOf(DomainValidationException.class);
        assertThatThrownBy(() -> new ProductSpec("가".repeat(31), "값")).isInstanceOf(DomainValidationException.class);
        assertThatThrownBy(() -> new ProductSpec("소재", "가".repeat(201))).isInstanceOf(DomainValidationException.class);
    }

    @Test
    void 빈_항목과_같은_이름_저장할_수_없는_글자는_받지_않는다() {
        assertThatThrownBy(() -> new ProductSpec(" ", "값")).isInstanceOf(DomainValidationException.class);
        assertThatThrownBy(() -> new ProductSpec("소재", null)).isInstanceOf(DomainValidationException.class);
        assertThatThrownBy(
                        () -> new ProductDetail("", List.of(new ProductSpec("소재", "면"), new ProductSpec("소재 ", "마"))))
                .isInstanceOf(DomainValidationException.class);
        assertThatThrownBy(() -> new ProductDetail("a\0b", List.of())).isInstanceOf(DomainValidationException.class);
    }
}
