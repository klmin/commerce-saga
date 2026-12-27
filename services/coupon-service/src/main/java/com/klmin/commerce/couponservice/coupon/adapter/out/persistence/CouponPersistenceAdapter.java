package com.klmin.commerce.couponservice.coupon.adapter.out.persistence;

import com.klmin.commerce.couponservice.coupon.application.port.out.CouponPort;
import com.klmin.commerce.couponservice.coupon.domain.Coupon;
import com.klmin.commerce.couponservice.coupon.domain.Money;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

@Component
class CouponPersistenceAdapter implements CouponPort {

    // 행 락을 미리 잡지 않는다. UPDATE 가 행 락을 잡고 조건을 다시 보므로 수량을 넘지 않는다 (ADR 0028 결정 3)
    private static final String INCREASE_ISSUED = """
            update coupons set issued_quantity = issued_quantity + 1
             where id = ? and issued_quantity < total_quantity and issue_starts_at <= ? and ? < issue_ends_at
            """;

    private final CouponJpaRepository repository;
    private final JdbcClient jdbc;

    CouponPersistenceAdapter(CouponJpaRepository repository, JdbcClient jdbc) {
        this.repository = repository;
        this.jdbc = jdbc;
    }

    @Override
    public Optional<Coupon> findById(UUID couponId) {
        return repository
                .findById(couponId)
                .map(e -> Coupon.restore(
                        e.getId(),
                        e.getName(),
                        Money.of(e.getDiscountAmount()),
                        Money.of(e.getMinOrderAmount()),
                        e.getTotalQuantity(),
                        e.getIssueStartsAt(),
                        e.getIssueEndsAt(),
                        e.getExpiresAt(),
                        e.getCreatedAt(),
                        e.getIssueMethod()));
    }

    @Override
    public void insert(Coupon c) {
        repository.save(new CouponJpaEntity(
                c.id(),
                c.name(),
                c.discountAmount().value(),
                c.minOrderAmount().value(),
                c.totalQuantity(),
                c.issueStartsAt(),
                c.issueEndsAt(),
                c.expiresAt(),
                c.createdAt(),
                c.issueMethod()));
    }

    @Override
    public boolean increaseIssued(UUID couponId, Instant now) {
        Timestamp at = Timestamp.from(now);
        return jdbc.sql(INCREASE_ISSUED).params(couponId, at, at).update() == 1;
    }
}
