package com.klmin.commerce.orderservice.order.adapter.in.web;

import com.klmin.commerce.orderservice.order.application.port.in.GetSalesUseCase;
import com.klmin.commerce.orderservice.order.application.port.in.ListMyOrdersQuery;
import com.klmin.commerce.orderservice.order.application.port.in.ListMyOrdersUseCase;
import com.klmin.commerce.orderservice.order.application.port.in.SalesPageQuery;
import com.klmin.commerce.orderservice.order.application.port.in.SalesPageQuery.Period;
import com.klmin.commerce.orderservice.order.application.port.in.SalesResult;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import java.util.function.Function;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 매출 통계 (ADR 0049). ADMIN 만 (SecurityConfig 의 {@code /admin/**}). 순매출 = paid - refunded.
 * 회원은 userId 로만 준다. 이름은 화면이 auth-service 에서 따로 읽는다
 */
@RestController
@RequestMapping("/admin/sales")
class AdminSalesController {

    private final GetSalesUseCase sales;
    private final ListMyOrdersUseCase orders;

    AdminSalesController(GetSalesUseCase sales, ListMyOrdersUseCase orders) {
        this.sales = sales;
        this.orders = orders;
    }

    @GetMapping
    OverviewResponse overview() {
        SalesResult.Overview overview = sales.overview();
        return new OverviewResponse(
                overview.total(),
                overview.days().stream().map(DayResponse::from).toList());
    }

    @GetMapping("/customers")
    PageResponse<CustomerResponse> customers(
            @RequestParam(defaultValue = "LAST_30_DAYS") Period period,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        return PageResponse.of(sales.customers(new SalesPageQuery(period, page, size)), CustomerResponse::from);
    }

    /** 회원 한 명의 주문 (최신순). 본인 주문 목록과 같은 내용이고 다음 쪽은 마지막 orderId 를 before 로 */
    @GetMapping("/customers/{userId}/orders")
    List<OrderSummaryResponse> customerOrders(
            @PathVariable UUID userId,
            @RequestParam(required = false) UUID before,
            @RequestParam(defaultValue = "20") int size) {
        return orders.listMyOrders(new ListMyOrdersQuery(userId, before, size)).stream()
                .map(OrderSummaryResponse::from)
                .toList();
    }

    @GetMapping("/products")
    PageResponse<SalesResult.Product> products(
            @RequestParam(defaultValue = "LAST_30_DAYS") Period period,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        return PageResponse.of(sales.products(new SalesPageQuery(period, page, size)), Function.identity());
    }

    @GetMapping("/products/{productId}/days")
    ProductDaysResponse productDays(@PathVariable UUID productId) {
        return new ProductDaysResponse(sales.productDays(productId));
    }

    @GetMapping("/products/{productId}/buyers")
    PageResponse<SalesResult.Buyer> buyers(
            @PathVariable UUID productId,
            @RequestParam(defaultValue = "LAST_30_DAYS") Period period,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        return PageResponse.of(sales.buyers(productId, new SalesPageQuery(period, page, size)), Function.identity());
    }

    record OverviewResponse(SalesResult total, List<DayResponse> days) {}

    record DayResponse(LocalDate date, long buyers, long orders, long paid, long refunded) {

        static DayResponse from(SalesResult.Day day) {
            return new DayResponse(
                    day.date(),
                    day.buyers(),
                    day.sales().orders(),
                    day.sales().paid(),
                    day.sales().refunded());
        }
    }

    record CustomerResponse(UUID userId, long orders, long paid, long refunded, Instant lastOrderedAt) {

        static CustomerResponse from(SalesResult.Customer c) {
            return new CustomerResponse(
                    c.userId(), c.sales().orders(), c.sales().paid(), c.sales().refunded(), c.lastOrderedAt());
        }
    }

    record ProductDaysResponse(List<SalesResult.ProductDay> days) {}

    record PageResponse<T>(List<T> items, boolean hasNext) {

        static <S, T> PageResponse<T> of(SalesResult.Page<S> page, Function<S, T> mapper) {
            return new PageResponse<>(page.items().stream().map(mapper).toList(), page.hasNext());
        }
    }
}
