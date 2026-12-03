package com.klmin.commerce.couponservice.coupon.adapter.out.persistence;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

interface CouponUsageJpaRepository extends JpaRepository<CouponUsageJpaEntity, UUID> {
}
