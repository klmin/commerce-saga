package com.klmin.commerce.orderservice.review.adapter.out.persistence;

import com.klmin.commerce.orderservice.review.application.port.out.ProductRatingPort;
import com.klmin.commerce.orderservice.review.domain.ProductRating;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

@Component
class ProductRatingPersistenceAdapter implements ProductRatingPort {

    private static final String COUNT =
            "count(*) as ratings, coalesce(sum(rating), 0) as rating_sum, count(*) filter (where body <> '') as reviews";

    private final JdbcClient jdbc;

    ProductRatingPersistenceAdapter(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    // 바꾸는 값이 없어도 update 라서 있던 행도 잠기고, 먼저 잠근 트랜잭션이 커밋한 값을 돌려받는다
    @Override
    public ProductRating lock(UUID productId) {
        return jdbc.sql("""
                        insert into product_ratings (product_id) values (?)
                        on conflict (product_id) do update set product_id = excluded.product_id
                        returning ratings, rating_sum, reviews, version
                        """)
                .param(productId)
                .query((rs, n) -> new ProductRating(productId, totals(rs), rs.getLong("version")))
                .single();
    }

    @Override
    public ProductRating.Totals count(UUID productId) {
        return jdbc.sql("select " + COUNT + " from reviews where product_id = ? and hidden_at is null")
                .param(productId)
                .query((rs, n) -> totals(rs))
                .single();
    }

    @Override
    public void save(ProductRating rating) {
        ProductRating.Totals totals = rating.totals();
        jdbc.sql(
                        "update product_ratings set ratings = ?, rating_sum = ?, reviews = ?, version = ? where product_id = ?")
                .params(totals.ratings(), totals.ratingSum(), totals.reviews(), rating.version(), rating.productId())
                .update();
    }

    @Override
    public List<UUID> findOutdated(int limit) {
        return jdbc.sql("select product_id from (select product_id, " + COUNT + """
                         from reviews where hidden_at is null group by product_id) now
                        full join product_ratings announced using (product_id)
                        where (coalesce(now.ratings, 0), coalesce(now.rating_sum, 0), coalesce(now.reviews, 0))
                              is distinct from
                              (coalesce(announced.ratings, 0), coalesce(announced.rating_sum, 0),
                               coalesce(announced.reviews, 0))
                        order by product_id limit ?
                        """)
                .param(limit)
                .query(UUID.class)
                .list();
    }

    private static ProductRating.Totals totals(ResultSet rs) throws SQLException {
        return new ProductRating.Totals(rs.getLong("ratings"), rs.getLong("rating_sum"), rs.getLong("reviews"));
    }
}
