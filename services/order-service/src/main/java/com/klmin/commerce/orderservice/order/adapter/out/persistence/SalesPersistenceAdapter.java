package com.klmin.commerce.orderservice.order.adapter.out.persistence;

import com.klmin.commerce.orderservice.order.application.port.in.SalesResult;
import com.klmin.commerce.orderservice.order.application.port.out.LoadSalesPort;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/** 매출 장부 뷰(sales_ledger, V15)를 묶는 기준만 바꿔 읽는다. 판매 행(sold > 0)이 있는 주문만 주문 수로 센다 */
@Component
class SalesPersistenceAdapter implements LoadSalesPort {

    private static final String AMOUNTS = "coalesce(sum(paid), 0) as paid, coalesce(sum(refunded), 0) as refunded";
    private static final String ORDERS = "count(distinct order_id) filter (where sold > 0) as orders, " + AMOUNTS;
    private static final String BUYERS = "count(distinct user_id) filter (where sold > 0) as buyers";
    private static final String UNITS = "sum(sold) as sold, sum(returned) as returned, " + AMOUNTS;
    private static final String LAST_ORDERED = "max(occurred_at) filter (where sold > 0) as last_ordered_at";
    private static final String DAY = "(occurred_at at time zone :zone)::date as day";
    private static final String BEST_FIRST = " order by sum(paid) - sum(refunded) desc, 1 limit :limit offset :offset";

    private final JdbcClient jdbc;

    SalesPersistenceAdapter(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public SalesResult total() {
        return jdbc.sql("select " + ORDERS + " from sales_ledger")
                .query((rs, n) -> sales(rs))
                .single();
    }

    @Override
    public List<SalesResult.Day> days(Instant since, ZoneId zone) {
        return jdbc.sql("select " + DAY + ", " + BUYERS + ", " + ORDERS
                        + " from sales_ledger where occurred_at >= :since group by 1")
                .param("zone", zone.getId())
                .param("since", Timestamp.from(since))
                .query((rs, n) -> new SalesResult.Day(day(rs), rs.getLong("buyers"), sales(rs)))
                .list();
    }

    @Override
    public List<SalesResult.Customer> customers(Instant since, long offset, int limit) {
        return jdbc.sql("select user_id, " + ORDERS + ", " + LAST_ORDERED
                        + " from sales_ledger where occurred_at >= :since group by 1" + BEST_FIRST)
                .param("since", Timestamp.from(since))
                .param("offset", offset)
                .param("limit", limit)
                .query((rs, n) ->
                        new SalesResult.Customer(rs.getObject("user_id", UUID.class), sales(rs), lastOrderedAt(rs)))
                .list();
    }

    @Override
    public List<SalesResult.Product> products(Instant since, long offset, int limit) {
        return jdbc.sql("select product_id, " + UNITS + " from sales_ledger where occurred_at >= :since group by 1"
                        + BEST_FIRST)
                .param("since", Timestamp.from(since))
                .param("offset", offset)
                .param("limit", limit)
                .query((rs, n) -> new SalesResult.Product(
                        rs.getObject("product_id", UUID.class),
                        rs.getLong("sold"),
                        rs.getLong("returned"),
                        rs.getLong("paid"),
                        rs.getLong("refunded")))
                .list();
    }

    @Override
    public List<SalesResult.ProductDay> productDays(UUID productId, Instant since, ZoneId zone) {
        return jdbc.sql("select " + DAY + ", " + UNITS
                        + " from sales_ledger where product_id = :productId and occurred_at >= :since group by 1")
                .param("zone", zone.getId())
                .param("productId", productId)
                .param("since", Timestamp.from(since))
                .query((rs, n) -> new SalesResult.ProductDay(
                        day(rs),
                        rs.getLong("sold"),
                        rs.getLong("returned"),
                        rs.getLong("paid"),
                        rs.getLong("refunded")))
                .list();
    }

    @Override
    public List<SalesResult.Buyer> buyers(UUID productId, Instant since, long offset, int limit) {
        return jdbc.sql("select user_id, " + UNITS + ", " + LAST_ORDERED
                        + " from sales_ledger where product_id = :productId and occurred_at >= :since group by 1"
                        + BEST_FIRST)
                .param("productId", productId)
                .param("since", Timestamp.from(since))
                .param("offset", offset)
                .param("limit", limit)
                .query((rs, n) -> new SalesResult.Buyer(
                        rs.getObject("user_id", UUID.class),
                        rs.getLong("sold"),
                        rs.getLong("returned"),
                        rs.getLong("paid"),
                        rs.getLong("refunded"),
                        lastOrderedAt(rs)))
                .list();
    }

    private static SalesResult sales(ResultSet rs) throws SQLException {
        return new SalesResult(rs.getLong("orders"), rs.getLong("paid"), rs.getLong("refunded"));
    }

    private static LocalDate day(ResultSet rs) throws SQLException {
        return rs.getObject("day", LocalDate.class);
    }

    private static Instant lastOrderedAt(ResultSet rs) throws SQLException {
        return Optional.ofNullable(rs.getTimestamp("last_ordered_at"))
                .map(Timestamp::toInstant)
                .orElse(null);
    }
}
