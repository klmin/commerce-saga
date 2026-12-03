package com.klmin.commerce.notificationservice.restock.domain;

import java.util.Objects;
import java.util.UUID;

/**
 * 상품별 "살 수 있음" 읽기 모델 (ADR 0026). inventory.events 의 version 이 저장된 것보다 클 때만 바뀐다:
 * 같은 이벤트의 재전달·처음 알림·다시 보내기의 같은 version·늦게 온 옛 이벤트는 건너뛴다. 이 비교가 멱등이다.
 * 이벤트를 받기 전의 상품은 품절(version 0)로 본다(검색과 같은 기본값, ADR 0025)
 */
public final class ProductAvailability {

    private final UUID productId;
    private boolean inStock;
    private long version;

    private ProductAvailability(UUID productId, boolean inStock, long version) {
        if (version < 0) {
            throw new IllegalArgumentException("version must not be negative");
        }
        this.productId = Objects.requireNonNull(productId, "productId");
        this.inStock = inStock;
        this.version = version;
    }

    public static ProductAvailability restore(UUID productId, boolean inStock, long version) {
        return new ProductAvailability(productId, inStock, version);
    }

    /** 이벤트를 받기 전: 품절, version 0 */
    public static ProductAvailability unknown(UUID productId) {
        return new ProductAvailability(productId, false, 0);
    }

    /**
     * 전환 이벤트를 반영한다.
     *
     * @return 반영했으면 true, 같은·옛 version 이라 건너뛰었으면 false
     */
    public boolean apply(boolean inStock, long version) {
        if (version < 1) {
            throw new IllegalArgumentException("event version must be positive");
        }
        if (version <= this.version) {
            return false;
        }
        this.inStock = inStock;
        this.version = version;
        return true;
    }

    public UUID productId() {
        return productId;
    }

    public boolean inStock() {
        return inStock;
    }

    public long version() {
        return version;
    }
}
