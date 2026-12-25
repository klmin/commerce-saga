package com.klmin.commerce.productservice.product.adapter.out.persistence;

import com.klmin.commerce.productservice.product.application.port.out.ProductDetailPort;
import com.klmin.commerce.productservice.product.domain.ProductDetail;
import com.klmin.commerce.productservice.product.domain.ProductDetailChange;
import com.klmin.commerce.productservice.product.domain.ProductId;
import java.util.Optional;
import org.springframework.stereotype.Component;

@Component
class ProductDetailPersistenceAdapter implements ProductDetailPort {

    private final ProductDetailJpaRepository detailRepository;
    private final ProductAuditLogJpaRepository auditLogRepository;

    ProductDetailPersistenceAdapter(
            ProductDetailJpaRepository detailRepository, ProductAuditLogJpaRepository auditLogRepository) {
        this.detailRepository = detailRepository;
        this.auditLogRepository = auditLogRepository;
    }

    @Override
    public Optional<ProductDetail> findDetail(ProductId productId) {
        return detailRepository.findById(productId.value()).map(e -> DetailJson.toDomain(e.getBody(), e.getSpecs()));
    }

    @Override
    public void save(ProductDetailChange change) {
        detailRepository.save(new ProductDetailJpaEntity(
                change.productId().value(),
                change.after().body(),
                DetailJson.specs(change.after()),
                change.changedAt()));
        auditLogRepository.save(ProductAuditLogJpaEntity.detailChanged(change));
    }
}
