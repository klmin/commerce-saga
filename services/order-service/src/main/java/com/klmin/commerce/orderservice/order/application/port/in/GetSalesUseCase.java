package com.klmin.commerce.orderservice.order.application.port.in;

import java.util.List;
import java.util.UUID;

/** 관리자 매출 통계 (ADR 0049) */
public interface GetSalesUseCase {

    SalesResult.Overview overview();

    SalesResult.Page<SalesResult.Customer> customers(SalesPageQuery query);

    SalesResult.Page<SalesResult.Product> products(SalesPageQuery query);

    /** 상품 하나의 최근 30일, 오래된 날부터 */
    List<SalesResult.ProductDay> productDays(UUID productId);

    SalesResult.Page<SalesResult.Buyer> buyers(UUID productId, SalesPageQuery query);
}
