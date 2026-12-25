package com.klmin.commerce.productservice.product.adapter.out.persistence;

import com.klmin.commerce.productservice.product.domain.ProductDetail;
import com.klmin.commerce.productservice.product.domain.ProductSpec;
import java.util.List;

/** 관리 이력에 남기는 상세 정보 (jsonb). 정보 표는 product_details.specs 와 같은 모양 */
record DetailJson(String body, List<Spec> specs) {

    record Spec(String name, String value) {}

    static DetailJson from(ProductDetail detail) {
        return new DetailJson(detail.body(), specs(detail));
    }

    static List<Spec> specs(ProductDetail detail) {
        return detail.specs().stream().map(s -> new Spec(s.name(), s.value())).toList();
    }

    static ProductDetail toDomain(String body, List<Spec> specs) {
        return new ProductDetail(
                body,
                specs.stream().map(s -> new ProductSpec(s.name(), s.value())).toList());
    }
}
