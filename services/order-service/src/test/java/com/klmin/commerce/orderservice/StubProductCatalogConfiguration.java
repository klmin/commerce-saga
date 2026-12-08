package com.klmin.commerce.orderservice;

import com.klmin.commerce.orderservice.order.application.port.out.CouponCheckPort;
import com.klmin.commerce.orderservice.order.application.port.out.ProductCatalogPort;
import com.klmin.commerce.orderservice.order.application.port.out.StockCheckPort;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;

import java.util.Optional;

/**
 * 통합 테스트용 상품 가격: 모든 상품이 판매 중이고 1,000원 (product-service 없이 주문 흐름을 본다).
 * 주문 전 재고 확인은 "확인 못 함"으로 둔다(inventory-service 없이): 재고 판단은 Saga 재고 예약 응답이 한다 (ADR 0025).
 * 주문 전 쿠폰 확인도 "확인 못 함"(coupon-service 없이): 쿠폰 판단은 Saga 쿠폰 단계 응답이 한다 (ADR 0030)
 */
@TestConfiguration(proxyBeanMethods = false)
public class StubProductCatalogConfiguration {

    public static final long PRICE = 1_000L;

    @Bean
    @Primary
    ProductCatalogPort stubProductCatalog() {
        return ids -> ids.stream().map(id -> new ProductCatalogPort.CatalogProduct(id, "상품 " + id, PRICE, true)).toList();
    }

    @Bean
    @Primary
    StockCheckPort stubStockCheck() {
        return ids -> Optional.empty();
    }

    @Bean
    @Primary
    CouponCheckPort stubCouponCheck() {
        return (userId, userCouponId, discountAmount, orderAmount) -> Optional.empty();
    }
}
