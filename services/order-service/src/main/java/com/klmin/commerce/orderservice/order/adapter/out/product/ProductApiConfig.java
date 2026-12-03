package com.klmin.commerce.orderservice.order.adapter.out.product;

import org.springframework.context.annotation.Configuration;
import org.springframework.web.service.registry.ImportHttpServices;

/** {@link ProductApi} 를 HTTP 서비스 그룹 {@code product} 로 등록한다 */
@Configuration(proxyBeanMethods = false)
@ImportHttpServices(group = ProductApiConfig.GROUP, types = ProductApi.class)
class ProductApiConfig {

    static final String GROUP = "product";
}
