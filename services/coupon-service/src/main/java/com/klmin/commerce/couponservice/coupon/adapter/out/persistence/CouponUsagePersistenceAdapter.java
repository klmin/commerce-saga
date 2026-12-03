package com.klmin.commerce.couponservice.coupon.adapter.out.persistence;

import com.klmin.commerce.couponservice.coupon.application.port.out.CouponUsagePort;
import com.klmin.commerce.couponservice.coupon.domain.CouponUsage;
import com.klmin.commerce.couponservice.coupon.domain.UserId;
import org.springframework.stereotype.Component;

import java.util.Optional;
import java.util.UUID;

@Component
class CouponUsagePersistenceAdapter implements CouponUsagePort {

    private final CouponUsageJpaRepository repository;

    CouponUsagePersistenceAdapter(CouponUsageJpaRepository repository) {
        this.repository = repository;
    }

    @Override
    public Optional<CouponUsage> findByOrderId(UUID orderId) {
        return repository.findById(orderId).map(e -> CouponUsage.restore(e.getOrderId(), e.getUserCouponId(),
                e.getUserId() == null ? null : UserId.of(e.getUserId()), e.getStatus(), e.getReason(),
                e.getCreatedAt(), e.getUpdatedAt()));
    }

    @Override
    public void insert(CouponUsage usage) {
        repository.save(new CouponUsageJpaEntity(usage.orderId(), usage.userCouponId(),
                usage.userId() == null ? null : usage.userId().value(), usage.status(), usage.reason(),
                usage.createdAt(), usage.updatedAt()));
    }

    // 같은 트랜잭션에서 조회한 영속 엔티티에 값만 옮긴다 (@Version 으로 동시 변경 감지)
    @Override
    public void update(CouponUsage usage) {
        CouponUsageJpaEntity entity = repository.findById(usage.orderId())
                .orElseThrow(() -> new IllegalStateException("coupon usage not found: " + usage.orderId()));
        entity.changeStatus(usage.status(), usage.updatedAt());
    }
}
