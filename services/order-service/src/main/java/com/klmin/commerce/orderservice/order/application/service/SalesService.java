package com.klmin.commerce.orderservice.order.application.service;

import com.klmin.commerce.orderservice.order.application.port.in.GetSalesUseCase;
import com.klmin.commerce.orderservice.order.application.port.in.SalesPageQuery;
import com.klmin.commerce.orderservice.order.application.port.in.SalesResult;
import com.klmin.commerce.orderservice.order.application.port.out.LoadSalesPort;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 매출 통계 (ADR 0049). 하루는 한국 시간이고, 최근 30일은 오늘을 포함한다 */
@Service
@Transactional(readOnly = true)
class SalesService implements GetSalesUseCase {

    static final int DAYS = 30;
    private static final ZoneId ZONE = ZoneId.of("Asia/Seoul");

    private final LoadSalesPort sales;
    private final Clock clock;

    SalesService(LoadSalesPort sales, Clock clock) {
        this.sales = sales;
        this.clock = clock;
    }

    @Override
    public SalesResult.Overview overview() {
        LocalDate first = firstDay();
        Map<LocalDate, SalesResult.Day> days = byDate(sales.days(startOf(first), ZONE), SalesResult.Day::date);
        return new SalesResult.Overview(
                sales.total(),
                dates(first)
                        .map(date -> days.getOrDefault(date, new SalesResult.Day(date, SalesResult.NONE)))
                        .toList());
    }

    @Override
    public SalesResult.Page<SalesResult.Customer> customers(SalesPageQuery query) {
        return page(query, sales::customers);
    }

    @Override
    public SalesResult.Page<SalesResult.Product> products(SalesPageQuery query) {
        return page(query, sales::products);
    }

    @Override
    public List<SalesResult.ProductDay> productDays(UUID productId) {
        LocalDate first = firstDay();
        Map<LocalDate, SalesResult.ProductDay> days =
                byDate(sales.productDays(productId, startOf(first), ZONE), SalesResult.ProductDay::date);
        return dates(first)
                .map(date -> days.getOrDefault(date, SalesResult.ProductDay.none(date)))
                .toList();
    }

    @Override
    public SalesResult.Page<SalesResult.Buyer> buyers(UUID productId, SalesPageQuery query) {
        return page(query, (since, offset, limit) -> sales.buyers(productId, since, offset, limit));
    }

    // 하나 더 읽어 다음 쪽이 있는지 안다
    private <T> SalesResult.Page<T> page(SalesPageQuery query, Slice<T> slice) {
        Instant since = switch (query.period()) {
            case LAST_30_DAYS -> startOf(firstDay());
            case ALL -> Instant.EPOCH;
        };
        List<T> rows = slice.load(since, (long) query.page() * query.size(), query.size() + 1);
        boolean hasNext = rows.size() > query.size();
        return new SalesResult.Page<>(hasNext ? rows.subList(0, query.size()) : rows, hasNext);
    }

    private LocalDate firstDay() {
        return LocalDate.now(clock.withZone(ZONE)).minusDays(DAYS - 1);
    }

    private static Instant startOf(LocalDate date) {
        return date.atStartOfDay(ZONE).toInstant();
    }

    private static Stream<LocalDate> dates(LocalDate first) {
        return first.datesUntil(first.plusDays(DAYS));
    }

    private static <T> Map<LocalDate, T> byDate(List<T> rows, Function<T, LocalDate> date) {
        return rows.stream().collect(Collectors.toMap(date, Function.identity()));
    }

    @FunctionalInterface
    private interface Slice<T> {
        List<T> load(Instant since, long offset, int limit);
    }
}
