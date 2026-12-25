package com.klmin.commerce.productservice.product.application.port.out;

import com.klmin.commerce.productservice.product.domain.ProductDetail;
import com.klmin.commerce.productservice.product.domain.ProductDetailChange;
import com.klmin.commerce.productservice.product.domain.ProductId;
import java.util.Optional;

public interface ProductDetailPort {

    Optional<ProductDetail> findDetail(ProductId productId);

    /** 바뀐 상세 정보와 관리 이력을 함께 저장한다 (상품 행을 잠근 트랜잭션 안에서) */
    void save(ProductDetailChange change);
}
