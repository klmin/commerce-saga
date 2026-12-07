package com.klmin.commerce.orderservice.order.adapter.out.coupon;

import org.springframework.context.annotation.Configuration;
import org.springframework.web.service.registry.ImportHttpServices;

/** {@link CouponApi} 를 HTTP 서비스 그룹 {@code coupon} 으로 등록한다 */
@Configuration(proxyBeanMethods = false)
@ImportHttpServices(group = CouponApiConfig.GROUP, types = CouponApi.class)
class CouponApiConfig {

    static final String GROUP = "coupon";
}
