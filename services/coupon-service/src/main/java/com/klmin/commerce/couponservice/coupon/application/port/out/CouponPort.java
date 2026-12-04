package com.klmin.commerce.couponservice.coupon.application.port.out;

import com.klmin.commerce.couponservice.coupon.domain.Coupon;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

/** 쿠폰 정의 저장 */
public interface CouponPort {

    Optional<Coupon> findById(UUID couponId);

    void insert(Coupon coupon);

    /**
     * 발급 수를 하나 늘린다. 남은 수량이 있고 now 가 발급 기간 안일 때만 (조건부 UPDATE, 행 락 안에서 조건을 다시 본다).
     * 호출한 트랜잭션이 롤백되면 되돌아간다
     *
     * @return 늘렸으면 true
     */
    boolean increaseIssued(UUID couponId, Instant now);
}
