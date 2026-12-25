package com.klmin.commerce.productservice.wish.application.port.out;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public interface WishPort {

    List<UUID> findByUser(UUID userId);

    boolean exists(UUID userId, UUID productId);

    /** 이미 있으면 그대로 둔다 */
    void insert(UUID userId, UUID productId, Instant now);

    void delete(UUID userId, UUID productId);

    int count(UUID userId);
}
