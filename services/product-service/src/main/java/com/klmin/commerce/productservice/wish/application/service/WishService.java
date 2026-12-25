package com.klmin.commerce.productservice.wish.application.service;

import com.klmin.commerce.productservice.product.application.port.in.GetProductUseCase;
import com.klmin.commerce.productservice.wish.application.WishLimitExceededException;
import com.klmin.commerce.productservice.wish.application.port.in.WishUseCase;
import com.klmin.commerce.productservice.wish.application.port.out.WishPort;
import java.time.Clock;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class WishService implements WishUseCase {

    private final WishPort wishes;
    private final GetProductUseCase products;
    private final Clock clock;

    WishService(WishPort wishes, GetProductUseCase products, Clock clock) {
        this.wishes = wishes;
        this.products = products;
        this.clock = clock;
    }

    @Override
    @Transactional(readOnly = true)
    public List<UUID> wishes(UUID userId) {
        return wishes.findByUser(userId);
    }

    // 동시에 누르면 최대 수를 한두 개 넘을 수 있다. 목록 크기를 막으려는 값이라 잠그지 않는다
    @Override
    @Transactional
    public void add(UUID userId, UUID productId) {
        if (wishes.exists(userId, productId)) {
            return;
        }
        products.get(productId);
        if (wishes.count(userId) >= MAX_WISHES) {
            throw new WishLimitExceededException(MAX_WISHES);
        }
        wishes.insert(userId, productId, clock.instant());
    }

    @Override
    @Transactional
    public void remove(UUID userId, UUID productId) {
        wishes.delete(userId, productId);
    }
}
