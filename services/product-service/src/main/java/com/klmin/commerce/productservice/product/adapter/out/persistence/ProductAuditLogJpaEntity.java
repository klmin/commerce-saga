package com.klmin.commerce.productservice.product.adapter.out.persistence;

import com.klmin.commerce.productservice.product.domain.ProductAction;
import com.klmin.commerce.productservice.product.domain.ProductDetailChange;
import com.klmin.commerce.productservice.product.domain.ProductSnapshot;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/** 상품 관리 이력. INSERT 만 한다. before_* 는 등록이면 null, 옮겨 온 옛 가격 이력은 가격만 있다 */
@Entity
@Table(name = "product_audit_log")
class ProductAuditLogJpaEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "product_id", nullable = false, updatable = false)
    private UUID productId;

    @Column(name = "action", nullable = false, updatable = false)
    private String action;

    @Column(name = "before_name", updatable = false)
    private String beforeName;

    @Column(name = "before_description", updatable = false)
    private String beforeDescription;

    @Column(name = "before_price", updatable = false)
    private Long beforePrice;

    @Column(name = "before_on_sale", updatable = false)
    private Boolean beforeOnSale;

    @Column(name = "after_name", updatable = false)
    private String afterName;

    @Column(name = "after_description", updatable = false)
    private String afterDescription;

    @Column(name = "after_price", updatable = false)
    private Long afterPrice;

    @Column(name = "after_on_sale", updatable = false)
    private Boolean afterOnSale;

    // 카테고리(ADR 0021, V4) 전의 이력은 null
    @Column(name = "before_category_code", updatable = false)
    private String beforeCategoryCode;

    @Column(name = "after_category_code", updatable = false)
    private String afterCategoryCode;

    // 이미지(9-2, V5) 전의 이력은 null
    @Column(name = "before_image_key", updatable = false)
    private String beforeImageKey;

    @Column(name = "after_image_key", updatable = false)
    private String afterImageKey;

    // 상세 정보 변경(ADR 0047, V7)에만 있고 다른 이력은 null
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "before_detail", updatable = false)
    private DetailJson beforeDetail;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "after_detail", updatable = false)
    private DetailJson afterDetail;

    @Column(name = "changed_by", nullable = false, updatable = false)
    private UUID changedBy;

    @Column(name = "changed_at", nullable = false, updatable = false)
    private Instant changedAt;

    protected ProductAuditLogJpaEntity() {}

    ProductAuditLogJpaEntity(
            UUID productId,
            String action,
            String beforeName,
            String beforeDescription,
            Long beforePrice,
            Boolean beforeOnSale,
            String beforeCategoryCode,
            String beforeImageKey,
            String afterName,
            String afterDescription,
            Long afterPrice,
            Boolean afterOnSale,
            String afterCategoryCode,
            String afterImageKey,
            UUID changedBy,
            Instant changedAt) {
        this.beforeImageKey = beforeImageKey;
        this.afterImageKey = afterImageKey;
        this.beforeCategoryCode = beforeCategoryCode;
        this.afterCategoryCode = afterCategoryCode;
        this.productId = productId;
        this.action = action;
        this.beforeName = beforeName;
        this.beforeDescription = beforeDescription;
        this.beforePrice = beforePrice;
        this.beforeOnSale = beforeOnSale;
        this.afterName = afterName;
        this.afterDescription = afterDescription;
        this.afterPrice = afterPrice;
        this.afterOnSale = afterOnSale;
        this.changedBy = changedBy;
        this.changedAt = changedAt;
    }

    /** 상세 정보만 바뀐 이력. 상품 값은 전·후가 같다 */
    static ProductAuditLogJpaEntity detailChanged(ProductDetailChange change) {
        ProductSnapshot p = change.product();
        String imageKey = p.image() == null ? null : p.image().value();
        String category = p.category().value();
        ProductAuditLogJpaEntity entity = new ProductAuditLogJpaEntity(
                change.productId().value(),
                ProductAction.DETAIL_CHANGED.name(),
                p.name(),
                p.description(),
                p.price().value(),
                p.onSale(),
                category,
                imageKey,
                p.name(),
                p.description(),
                p.price().value(),
                p.onSale(),
                category,
                imageKey,
                change.changedBy().value(),
                change.changedAt());
        entity.beforeDetail = DetailJson.from(change.before());
        entity.afterDetail = DetailJson.from(change.after());
        return entity;
    }

    DetailJson getBeforeDetail() {
        return beforeDetail;
    }

    DetailJson getAfterDetail() {
        return afterDetail;
    }

    String getAction() {
        return action;
    }

    String getBeforeName() {
        return beforeName;
    }

    String getBeforeDescription() {
        return beforeDescription;
    }

    Long getBeforePrice() {
        return beforePrice;
    }

    Boolean getBeforeOnSale() {
        return beforeOnSale;
    }

    String getAfterName() {
        return afterName;
    }

    String getAfterDescription() {
        return afterDescription;
    }

    Long getAfterPrice() {
        return afterPrice;
    }

    Boolean getAfterOnSale() {
        return afterOnSale;
    }

    String getBeforeCategoryCode() {
        return beforeCategoryCode;
    }

    String getAfterCategoryCode() {
        return afterCategoryCode;
    }

    String getBeforeImageKey() {
        return beforeImageKey;
    }

    String getAfterImageKey() {
        return afterImageKey;
    }

    UUID getChangedBy() {
        return changedBy;
    }

    Instant getChangedAt() {
        return changedAt;
    }
}
