package com.klmin.commerce.inventoryservice.stock.adapter.out.persistence;

import com.klmin.commerce.inventoryservice.stock.application.port.out.PersistenceContextPort;
import jakarta.persistence.EntityManager;
import org.springframework.stereotype.Component;

/** 지금 트랜잭션의 JPA 영속성 컨텍스트를 내보내고 비운다 (ADR 0027) */
@Component
class JpaPersistenceContextAdapter implements PersistenceContextPort {

    private final EntityManager entityManager;

    JpaPersistenceContextAdapter(EntityManager entityManager) {
        this.entityManager = entityManager;
    }

    @Override
    public void flushAndClear() {
        entityManager.flush();
        entityManager.clear();
    }
}
