package com.klmin.commerce.productservice.product.application.port.in;

import com.klmin.commerce.productservice.product.domain.ProductDetail;
import java.util.List;

/** 상품 상세 정보. 아직 쓰지 않은 상품은 빈 값 */
public record ProductDetailResult(String body, List<Spec> specs) {

    public record Spec(String name, String value) {}

    public static ProductDetailResult from(ProductDetail detail) {
        return new ProductDetailResult(
                detail.body(),
                detail.specs().stream().map(s -> new Spec(s.name(), s.value())).toList());
    }
}
