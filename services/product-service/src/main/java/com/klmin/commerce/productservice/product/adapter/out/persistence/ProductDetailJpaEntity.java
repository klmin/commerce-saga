package com.klmin.commerce.productservice.product.adapter.out.persistence;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/** 상품 상세 정보 (ADR 0047). 쓴 상품만 행이 있다 */
@Entity
@Table(name = "product_details")
class ProductDetailJpaEntity {

    @Id
    @Column(name = "product_id")
    private UUID productId;

    @Column(name = "body", nullable = false)
    private String body;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "specs", nullable = false)
    private List<DetailJson.Spec> specs;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected ProductDetailJpaEntity() {}

    ProductDetailJpaEntity(UUID productId, String body, List<DetailJson.Spec> specs, Instant updatedAt) {
        this.productId = productId;
        this.body = body;
        this.specs = specs;
        this.updatedAt = updatedAt;
    }

    String getBody() {
        return body;
    }

    List<DetailJson.Spec> getSpecs() {
        return specs;
    }
}
