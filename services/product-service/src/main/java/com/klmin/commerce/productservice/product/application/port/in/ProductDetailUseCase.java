package com.klmin.commerce.productservice.product.application.port.in;

import java.util.UUID;

/** 상품 상세 정보 읽기(공개)·바꾸기(ADMIN) (ADR 0047) */
public interface ProductDetailUseCase {

    /** 없는 상품이면 404, 상세 정보만 없으면 빈 값 */
    ProductDetailResult detail(UUID productId);

    ProductDetailResult changeDetail(ChangeProductDetailCommand command);
}
