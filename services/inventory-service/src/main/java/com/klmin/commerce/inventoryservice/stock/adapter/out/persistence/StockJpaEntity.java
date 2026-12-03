package com.klmin.commerce.inventoryservice.stock.adapter.out.persistence;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "stocks")
class StockJpaEntity {

    @Id
    @Column(name = "product_id")
    private UUID productId;

    @Column(nullable = false)
    private long available;

    @Column(nullable = false)
    private long reserved;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    // "살 수 있음 ↔ 품절" 전환마다 1씩 오른다 (V10, ADR 0025)
    @Column(name = "availability_version", nullable = false)
    private long availabilityVersion;

    protected StockJpaEntity() {
    }

    void change(long available, long reserved, long availabilityVersion, Instant updatedAt) {
        this.available = available;
        this.reserved = reserved;
        this.availabilityVersion = availabilityVersion;
        this.updatedAt = updatedAt;
    }

    long getAvailabilityVersion() {
        return availabilityVersion;
    }

    UUID getProductId() {
        return productId;
    }

    long getAvailable() {
        return available;
    }

    long getReserved() {
        return reserved;
    }

    Instant getUpdatedAt() {
        return updatedAt;
    }
}
