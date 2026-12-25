package com.klmin.commerce.productservice.product.application.service;

import com.klmin.commerce.productservice.product.application.ProductNotFoundException;
import com.klmin.commerce.productservice.product.application.port.in.ChangeProductDetailCommand;
import com.klmin.commerce.productservice.product.application.port.in.ProductDetailResult;
import com.klmin.commerce.productservice.product.application.port.in.ProductDetailUseCase;
import com.klmin.commerce.productservice.product.application.port.out.LoadProductPort;
import com.klmin.commerce.productservice.product.application.port.out.ProductDetailPort;
import com.klmin.commerce.productservice.product.application.port.out.ProductPort;
import com.klmin.commerce.productservice.product.domain.Product;
import com.klmin.commerce.productservice.product.domain.ProductDetail;
import com.klmin.commerce.productservice.product.domain.ProductDetailChange;
import com.klmin.commerce.productservice.product.domain.ProductId;
import com.klmin.commerce.productservice.product.domain.ProductSpec;
import com.klmin.commerce.productservice.product.domain.UserId;
import java.time.Clock;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 상품 상세 정보 (ADR 0047). 바꿀 때는 상품 행을 잠가 같은 상품의 동시 수정이 이력을 엇갈리게 남기지 않게 하고,
 * 상세 정보와 관리 이력을 한 트랜잭션에 저장한다. products 행은 바꾸지 않아 검색 색인(CDC)에 영향이 없다
 */
@Service
class ProductDetailService implements ProductDetailUseCase {

    private static final Logger log = LoggerFactory.getLogger(ProductDetailService.class);

    private final ProductPort productPort;
    private final LoadProductPort loadProductPort;
    private final ProductDetailPort detailPort;
    private final Clock clock;

    ProductDetailService(
            ProductPort productPort, LoadProductPort loadProductPort, ProductDetailPort detailPort, Clock clock) {
        this.productPort = productPort;
        this.loadProductPort = loadProductPort;
        this.detailPort = detailPort;
        this.clock = clock;
    }

    @Override
    @Transactional(readOnly = true)
    public ProductDetailResult detail(UUID productId) {
        if (!loadProductPort.exists(productId)) {
            throw new ProductNotFoundException(productId);
        }
        return ProductDetailResult.from(current(ProductId.of(productId)));
    }

    @Override
    @Transactional
    public ProductDetailResult changeDetail(ChangeProductDetailCommand command) {
        UserId changedBy = UserId.of(command.changedBy());
        ProductDetail after = new ProductDetail(
                command.body(),
                command.specs().stream()
                        .map(s -> new ProductSpec(s.name(), s.value()))
                        .toList());
        Product product = productPort
                .findByIdForUpdate(ProductId.of(command.productId()))
                .orElseThrow(() -> new ProductNotFoundException(command.productId()));
        ProductDetailChange.between(product, current(product.id()), after, changedBy, clock.instant())
                .ifPresent(change -> {
                    detailPort.save(change);
                    log.info("상세 정보 변경 (productId={}, by={})", command.productId(), command.changedBy());
                });
        return ProductDetailResult.from(after);
    }

    private ProductDetail current(ProductId productId) {
        return detailPort.findDetail(productId).orElse(ProductDetail.EMPTY);
    }
}
