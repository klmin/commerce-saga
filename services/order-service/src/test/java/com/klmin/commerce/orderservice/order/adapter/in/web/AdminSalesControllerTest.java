package com.klmin.commerce.orderservice.order.adapter.in.web;

import static com.klmin.commerce.orderservice.TestProductIds.pid;
import static com.klmin.commerce.orderservice.TestUserIds.uid;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.klmin.commerce.orderservice.common.config.SecurityConfig;
import com.klmin.commerce.orderservice.order.application.port.in.GetSalesUseCase;
import com.klmin.commerce.orderservice.order.application.port.in.ListMyOrdersQuery;
import com.klmin.commerce.orderservice.order.application.port.in.ListMyOrdersUseCase;
import com.klmin.commerce.orderservice.order.application.port.in.SalesPageQuery;
import com.klmin.commerce.orderservice.order.application.port.in.SalesPageQuery.Period;
import com.klmin.commerce.orderservice.order.application.port.in.SalesResult;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

@Import(SecurityConfig.class)
@WebMvcTest(AdminSalesController.class)
class AdminSalesControllerTest {

    @Autowired
    MockMvc mvc;

    @MockitoBean
    GetSalesUseCase sales;

    @MockitoBean
    ListMyOrdersUseCase orders;

    @Test
    void 관리자만_본다() throws Exception {
        for (String path : List.of(
                "/admin/sales",
                "/admin/sales/customers",
                "/admin/sales/products",
                "/admin/sales/customers/" + uid(1) + "/orders",
                "/admin/sales/products/" + pid(1) + "/buyers")) {
            mvc.perform(get(path)).andExpect(status().isUnauthorized());
            mvc.perform(get(path)
                            .with(jwt().jwt(j -> j.subject(uid(1).toString()))
                                    .authorities(new SimpleGrantedAuthority("ROLE_USER"))))
                    .andExpect(status().isForbidden());
        }
        verifyNoInteractions(sales, orders);
    }

    @Test
    void 총_매출과_날짜별() throws Exception {
        given(sales.overview())
                .willReturn(new SalesResult.Overview(
                        new SalesResult(3, 5_000, 1_000),
                        List.of(new SalesResult.Day(LocalDate.of(2026, 12, 25), 1, new SalesResult(1, 2_000, 0)))));

        mvc.perform(get("/admin/sales").with(admin()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total.paid").value(5_000))
                .andExpect(jsonPath("$.total.refunded").value(1_000))
                .andExpect(jsonPath("$.days[0].date").value("2026-12-25"))
                .andExpect(jsonPath("$.days[0].orders").value(1))
                .andExpect(jsonPath("$.days[0].buyers").value(1));
    }

    @Test
    void 회원별은_기본이_최근_30일이다() throws Exception {
        given(sales.customers(new SalesPageQuery(Period.LAST_30_DAYS, 0, 20)))
                .willReturn(new SalesResult.Page<>(
                        List.of(new SalesResult.Customer(
                                uid(1), new SalesResult(1, 2_000, 0), Instant.parse("2026-12-25T00:00:00Z"))),
                        true));

        mvc.perform(get("/admin/sales/customers").with(admin()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].userId").value(uid(1).toString()))
                .andExpect(jsonPath("$.items[0].lastOrderedAt").value("2026-12-25T00:00:00Z"))
                .andExpect(jsonPath("$.hasNext").value(true));
    }

    @Test
    void 물품별_판매와_산_회원() throws Exception {
        given(sales.products(new SalesPageQuery(Period.ALL, 1, 10)))
                .willReturn(
                        new SalesResult.Page<>(List.of(new SalesResult.Product(pid(1), 3, 1, 3_000, 1_000)), false));
        given(sales.buyers(pid(1), new SalesPageQuery(Period.ALL, 0, 20)))
                .willReturn(new SalesResult.Page<>(
                        List.of(new SalesResult.Buyer(uid(1), 3, 1, 3_000, 1_000, null)), false));

        mvc.perform(get("/admin/sales/products?period=ALL&page=1&size=10").with(admin()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].sold").value(3))
                .andExpect(jsonPath("$.items[0].returned").value(1));
        mvc.perform(get("/admin/sales/products/{id}/buyers?period=ALL", pid(1)).with(admin()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].userId").value(uid(1).toString()));
    }

    @Test
    void 회원의_주문은_주소의_회원_것이다() throws Exception {
        given(orders.listMyOrders(new ListMyOrdersQuery(uid(7), null, 20))).willReturn(List.of());

        mvc.perform(get("/admin/sales/customers/{id}/orders", uid(7)).with(admin()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(0));
    }

    @Test
    void 모르는_기간이나_범위_밖이면_400() throws Exception {
        mvc.perform(get("/admin/sales/customers?period=YEAR").with(admin())).andExpect(status().isBadRequest());
        mvc.perform(get("/admin/sales/customers?size=1000").with(admin())).andExpect(status().isBadRequest());
    }

    private static RequestPostProcessor admin() {
        return jwt().jwt(j -> j.subject(uid(100).toString())).authorities(new SimpleGrantedAuthority("ROLE_ADMIN"));
    }
}
