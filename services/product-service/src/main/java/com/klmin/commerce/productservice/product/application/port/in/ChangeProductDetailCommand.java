package com.klmin.commerce.productservice.product.application.port.in;

import java.util.List;
import java.util.UUID;

/** 상세 정보를 통째로 바꾼다. changedBy = 요청한 관리자(JWT sub), 관리 이력에 남는다 */
public record ChangeProductDetailCommand(UUID productId, String body, List<Spec> specs, UUID changedBy) {

    public record Spec(String name, String value) {}
}
