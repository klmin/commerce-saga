package com.klmin.commerce.couponservice.coupon.adapter.out.persistence;

import com.klmin.commerce.couponservice.coupon.domain.IssueMethod;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

/**
 * 쿠폰 정의. 발급 수(issued_quantity)는 조건부 UPDATE(JDBC)로만 늘리므로 엔티티에서 매핑하지 않는다
 * (JPA 가 읽은 값으로 덮어쓰지 않게, 새 행은 기본값 0)
 */
@Entity
@Table(name = "coupons")
class CouponJpaEntity {

    @Id
    private UUID id;

    @Column(nullable = false, length = 100)
    private String name;

    @Column(name = "discount_amount", nullable = false)
    private long discountAmount;

    @Column(name = "min_order_amount", nullable = false)
    private long minOrderAmount;

    @Column(name = "total_quantity", nullable = false)
    private int totalQuantity;

    @Column(name = "issue_starts_at", nullable = false)
    private Instant issueStartsAt;

    @Column(name = "issue_ends_at", nullable = false)
    private Instant issueEndsAt;

    @Column(name = "expires_at", nullable = false)
    private Instant expiresAt;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Enumerated(EnumType.STRING)
    @Column(name = "issue_method", nullable = false, length = 20)
    private IssueMethod issueMethod;

    protected CouponJpaEntity() {}

    CouponJpaEntity(
            UUID id,
            String name,
            long discountAmount,
            long minOrderAmount,
            int totalQuantity,
            Instant issueStartsAt,
            Instant issueEndsAt,
            Instant expiresAt,
            Instant createdAt,
            IssueMethod issueMethod) {
        this.id = id;
        this.name = name;
        this.discountAmount = discountAmount;
        this.minOrderAmount = minOrderAmount;
        this.totalQuantity = totalQuantity;
        this.issueStartsAt = issueStartsAt;
        this.issueEndsAt = issueEndsAt;
        this.expiresAt = expiresAt;
        this.createdAt = createdAt;
        this.issueMethod = issueMethod;
    }

    UUID getId() {
        return id;
    }

    String getName() {
        return name;
    }

    long getDiscountAmount() {
        return discountAmount;
    }

    long getMinOrderAmount() {
        return minOrderAmount;
    }

    int getTotalQuantity() {
        return totalQuantity;
    }

    Instant getIssueStartsAt() {
        return issueStartsAt;
    }

    Instant getIssueEndsAt() {
        return issueEndsAt;
    }

    Instant getExpiresAt() {
        return expiresAt;
    }

    Instant getCreatedAt() {
        return createdAt;
    }

    IssueMethod getIssueMethod() {
        return issueMethod;
    }
}
