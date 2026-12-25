package com.klmin.commerce.productservice;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.klmin.commerce.productservice.product.application.ProductNotFoundException;
import com.klmin.commerce.productservice.product.application.port.in.ManageProductUseCase;
import com.klmin.commerce.productservice.product.application.port.in.RegisterProductCommand;
import com.klmin.commerce.productservice.wish.application.WishLimitExceededException;
import com.klmin.commerce.productservice.wish.application.port.in.WishUseCase;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.testcontainers.junit.jupiter.Testcontainers;

/** 찜 (ADR 0050) */
@SpringBootTest(properties = "management.logging.export.enabled=false")
@Import(TestcontainersConfiguration.class)
@Testcontainers(disabledWithoutDocker = true)
class WishIntegrationTest {

    private static final UUID ADMIN = UUID.fromString("01900000-0000-7000-8001-000000000100");

    @Autowired
    WishUseCase wishes;

    @Autowired
    ManageProductUseCase manage;

    @Autowired
    JdbcClient jdbc;

    private final UUID me = UUID.randomUUID();
    private final UUID other = UUID.randomUUID();

    private UUID product() {
        return manage.register(new RegisterProductCommand("찜 상품", "", 1_000, ADMIN))
                .id();
    }

    @Test
    void 최근에_찜한_것부터_내_것만_보이고_지우면_빠진다() {
        UUID a = product();
        UUID b = product();
        wishes.add(me, a);
        wishes.add(me, b);
        wishes.add(other, a);
        // 다시 눌러도 순서가 바뀌지 않는다
        wishes.add(me, a);

        assertThat(wishes.wishes(me)).containsExactly(b, a);

        wishes.remove(me, a);
        wishes.remove(me, a);
        assertThat(wishes.wishes(me)).containsExactly(b);
        assertThat(wishes.wishes(other)).containsExactly(a);
    }

    @Test
    void 없는_상품은_찜할_수_없다() {
        assertThatThrownBy(() -> wishes.add(me, UUID.randomUUID())).isInstanceOf(ProductNotFoundException.class);
    }

    @Test
    void 동시에_눌러도_하나만_남는다() {
        UUID product = product();
        CompletableFuture.allOf(IntStream.range(0, 8)
                        .mapToObj(i -> CompletableFuture.runAsync(() -> wishes.add(me, product)))
                        .toArray(CompletableFuture[]::new))
                .join();
        assertThat(wishes.wishes(me)).containsExactly(product);
    }

    @Test
    void 최대_수를_넘으면_거절하고_이미_찜한_것은_그대로_성공한다() {
        UUID first = product();
        wishes.add(me, first);
        jdbc.sql("""
                        with added as (
                            insert into products (id, name, description, price, on_sale, category_code, created_at, updated_at)
                            select gen_random_uuid(), 'x', '', 1, true, category_code, created_at, updated_at
                            from products, generate_series(1, ?) where id = ?
                            returning id)
                        insert into wishes select ?, id, now() from added""").params(WishUseCase.MAX_WISHES - 1, first, me).update();

        assertThatThrownBy(() -> wishes.add(me, product())).isInstanceOf(WishLimitExceededException.class);
        wishes.add(me, first);
        assertThat(wishes.wishes(me)).hasSize(WishUseCase.MAX_WISHES);
    }
}
