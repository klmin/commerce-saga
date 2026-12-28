package com.klmin.commerce.orderservice.order.application.port.in;

/** 최근 판매 수량이 마지막으로 알린 것과 다른 상품을 찾아 알린다 (ADR 0064) */
public interface AnnounceProductSalesUseCase {

    /** @return 이번에 알린 상품 수 */
    int announce();
}
