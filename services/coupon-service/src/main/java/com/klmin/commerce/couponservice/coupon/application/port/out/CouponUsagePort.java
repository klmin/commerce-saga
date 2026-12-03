package com.klmin.commerce.couponservice.coupon.application.port.out;

import com.klmin.commerce.couponservice.coupon.domain.CouponUsage;

import java.util.Optional;
import java.util.UUID;

/** 주문별 쿠폰 사용 기록 (order_id 당 하나) */
public interface CouponUsagePort {

    Optional<CouponUsage> findByOrderId(UUID orderId);

    /** 같은 주문의 기록이 이미 있으면 PK 위반으로 실패한다 (트랜잭션 롤백 → 재전달 때 기록을 보고 다시 응답) */
    void insert(CouponUsage usage);

    void update(CouponUsage usage);
}
