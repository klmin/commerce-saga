package com.klmin.commerce.orderservice.order.adapter.out.coupon;

import org.springframework.http.HttpHeaders;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.service.annotation.GetExchange;
import org.springframework.web.service.annotation.HttpExchange;

import java.util.UUID;

/**
 * coupon-service 주문 전 쿠폰 확인 {@code GET /coupons/mine/{userCouponId}/usability} (ADR 0030). 사용자 쿠폰이라 요청의
 * access token 을 그대로 싣는다(coupon-service 가 sub 로 주인을 본다). 주소·타임아웃은 HTTP 서비스 그룹 {@code coupon}
 */
@HttpExchange("/coupons")
interface CouponApi {

    @GetExchange("/mine/{userCouponId}/usability")
    UsabilityResponse usability(@RequestHeader(HttpHeaders.AUTHORIZATION) String authorization,
                                @PathVariable UUID userCouponId, @RequestParam long discountAmount,
                                @RequestParam long orderAmount);

    record UsabilityResponse(Boolean usable, String reason) {
    }
}
