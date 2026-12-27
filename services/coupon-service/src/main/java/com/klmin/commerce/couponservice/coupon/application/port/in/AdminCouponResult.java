package com.klmin.commerce.couponservice.coupon.application.port.in;

import com.klmin.commerce.couponservice.coupon.domain.IssueMethod;
import java.time.Instant;
import java.util.UUID;

/** 관리자 쿠폰 목록 한 줄 (조회 DTO). usedQuantity = 지금 USED 인 받은 쿠폰 수 */
public record AdminCouponResult(
        UUID id,
        String name,
        long discountAmount,
        long minOrderAmount,
        int totalQuantity,
        int issuedQuantity,
        long usedQuantity,
        Instant issueStartsAt,
        Instant issueEndsAt,
        Instant expiresAt,
        Instant createdAt,
        IssueMethod issueMethod) {}
