package com.klmin.commerce.notificationservice.restock.domain;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * 재입고 알림 신청 (ADR 0026). 사용자 하나·상품 하나·한 번 알림. ACTIVE 에서 NOTIFIED(알림을 보냄) 또는 CANCELLED(취소)로
 * 한 번만 바뀐다. 같은 사용자·상품의 ACTIVE 신청은 하나뿐이다(저장소의 부분 유니크와 상품 행 락이 지킨다)
 */
public final class RestockSubscription {

    /** 사용자별 ACTIVE 신청 상한 (남용 방지) */
    public static final int MAX_ACTIVE_PER_USER = 100;

    public enum Status { ACTIVE, NOTIFIED, CANCELLED }

    private final UUID id;
    private final UUID userId;
    private final UUID productId;
    private final Instant createdAt;
    private Status status;

    private RestockSubscription(UUID id, UUID userId, UUID productId, Status status, Instant createdAt) {
        this.id = Objects.requireNonNull(id, "id");
        this.userId = Objects.requireNonNull(userId, "userId");
        this.productId = Objects.requireNonNull(productId, "productId");
        this.status = Objects.requireNonNull(status, "status");
        this.createdAt = Objects.requireNonNull(createdAt, "createdAt");
    }

    public static RestockSubscription create(UUID id, UUID userId, UUID productId, Instant now) {
        return new RestockSubscription(id, userId, productId, Status.ACTIVE, now);
    }

    public static RestockSubscription restore(UUID id, UUID userId, UUID productId, Status status, Instant createdAt) {
        return new RestockSubscription(id, userId, productId, status, createdAt);
    }

    public boolean isActive() {
        return status == Status.ACTIVE;
    }

    public UUID id() {
        return id;
    }

    public UUID userId() {
        return userId;
    }

    public UUID productId() {
        return productId;
    }

    public Status status() {
        return status;
    }

    public Instant createdAt() {
        return createdAt;
    }
}
