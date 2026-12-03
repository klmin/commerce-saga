package com.klmin.commerce.orderservice.order.adapter.out.inventory;

import org.springframework.context.annotation.Configuration;
import org.springframework.web.service.registry.ImportHttpServices;

/** {@link InventoryApi} 를 HTTP 서비스 그룹 {@code inventory} 로 등록한다 */
@Configuration(proxyBeanMethods = false)
@ImportHttpServices(group = InventoryApiConfig.GROUP, types = InventoryApi.class)
class InventoryApiConfig {

    static final String GROUP = "inventory";
}
