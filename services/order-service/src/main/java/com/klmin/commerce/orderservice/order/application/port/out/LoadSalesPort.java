package com.klmin.commerce.orderservice.order.application.port.out;

import com.klmin.commerce.orderservice.order.application.port.in.SalesResult;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;

/** 매출 장부 읽기 (ADR 0049). since 부터의 판매·환불만 본다. 목록은 순매출이 많은 순서 */
public interface LoadSalesPort {

    SalesResult total();

    /** 판매·환불이 있던 날만 */
    List<SalesResult.Day> days(Instant since, ZoneId zone);

    List<SalesResult.Customer> customers(Instant since, long offset, int limit);

    List<SalesResult.Product> products(Instant since, long offset, int limit);

    /** 판매·환불이 있던 날만 */
    List<SalesResult.ProductDay> productDays(UUID productId, Instant since, ZoneId zone);

    List<SalesResult.Buyer> buyers(UUID productId, Instant since, long offset, int limit);
}
