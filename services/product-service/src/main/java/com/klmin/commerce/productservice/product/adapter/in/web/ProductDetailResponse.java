package com.klmin.commerce.productservice.product.adapter.in.web;

import com.klmin.commerce.productservice.product.application.port.in.ProductDetailResult;
import java.util.List;

record ProductDetailResponse(String body, List<Spec> specs) {

    record Spec(String name, String value) {}

    static ProductDetailResponse from(ProductDetailResult detail) {
        return detail == null
                ? null
                : new ProductDetailResponse(
                        detail.body(),
                        detail.specs().stream()
                                .map(s -> new Spec(s.name(), s.value()))
                                .toList());
    }
}
