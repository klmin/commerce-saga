package com.klmin.commerce.productservice.product.domain;

import com.klmin.commerce.productservice.common.error.DomainValidationException;
import java.util.List;

/**
 * 상품 상세 정보 (ADR 0047): 상세 설명(글자 그대로, 줄바꿈만 살린다)과 상품 정보 표(적은 순서대로).
 * 상세 화면에서만 쓰고 목록·검색·주문은 모른다. 통째로 바꾸는 값이라 고치는 메서드가 없다
 */
public record ProductDetail(String body, List<ProductSpec> specs) {

    public static final int MAX_BODY_LENGTH = 2_000;
    public static final int MAX_SPECS = 20;

    /** 아직 쓰지 않은 상품 */
    public static final ProductDetail EMPTY = new ProductDetail("", List.of());

    public ProductDetail {
        body = DetailText.optional("body", body, MAX_BODY_LENGTH);
        specs = specs == null ? List.of() : List.copyOf(specs);
        if (specs.size() > MAX_SPECS) {
            throw new DomainValidationException("specs must be at most " + MAX_SPECS);
        }
        if (specs.stream().map(ProductSpec::name).distinct().count() != specs.size()) {
            throw new DomainValidationException("spec names must be distinct");
        }
    }
}
