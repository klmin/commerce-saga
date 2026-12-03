package com.klmin.commerce.inventoryservice.stock.adapter.in.web;

import com.klmin.commerce.inventoryservice.stock.application.port.in.GetStockUseCase;
import com.klmin.commerce.inventoryservice.stock.domain.ProductId;
import com.klmin.commerce.inventoryservice.stock.domain.Stock;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.Import;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.util.UUID;

import static org.mockito.BDDMockito.given;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@Import(com.klmin.commerce.inventoryservice.common.config.SecurityConfig.class)
@WebMvcTest(StockController.class)
class StockControllerTest {

    private static final UUID P1 = UUID.fromString("01900000-0000-7000-8000-0000000000a1");
    private static final UUID P9 = UUID.fromString("01900000-0000-7000-8000-0000000000a9");

    @Autowired
    MockMvc mvc;

    @MockitoBean
    GetStockUseCase getStockUseCase;

    @Test
    void getStock() throws Exception {
        given(getStockUseCase.getStock(P1)).willReturn(Stock.restore(ProductId.of(P1), 7, 3, Instant.now()));

        mvc.perform(get("/stocks/" + P1))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.productId").value(P1.toString()))
                .andExpect(jsonPath("$.available").value(7))
                .andExpect(jsonPath("$.reserved").value(3));
    }

    // 재고 행이 없는 상품은 404 가 아니라 가용 0 (ADR 0025)
    @Test
    void getStock_missingRow_returnsZero() throws Exception {
        given(getStockUseCase.getStock(P9)).willReturn(Stock.none(ProductId.of(P9), Instant.now()));

        mvc.perform(get("/stocks/" + P9))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.available").value(0))
                .andExpect(jsonPath("$.reserved").value(0));
    }

    @Test
    void getStock_invalidId_returns400() throws Exception {
        mvc.perform(get("/stocks/not-a-uuid")).andExpect(status().isBadRequest());
    }

    // 여러 상품 (order 의 주문 전 확인, ADR 0025)
    @Test
    void getStocks_byIds() throws Exception {
        given(getStockUseCase.getStocks(java.util.List.of(P1, P9))).willReturn(java.util.List.of(
                Stock.restore(ProductId.of(P1), 7, 3, Instant.now()), Stock.none(ProductId.of(P9), Instant.now())));

        mvc.perform(get("/stocks").param("ids", P1 + "," + P9))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].productId").value(P1.toString()))
                .andExpect(jsonPath("$.items[0].available").value(7))
                .andExpect(jsonPath("$.items[1].productId").value(P9.toString()))
                .andExpect(jsonPath("$.items[1].available").value(0));
    }

    @Test
    void getStocks_tooMany_isBadRequest() throws Exception {
        given(getStockUseCase.getStocks(org.mockito.ArgumentMatchers.anyList()))
                .willThrow(new com.klmin.commerce.inventoryservice.common.error.DomainValidationException("too many"));

        mvc.perform(get("/stocks").param("ids", P1.toString())).andExpect(status().isBadRequest());
        mvc.perform(get("/stocks").param("ids", "not-a-uuid")).andExpect(status().isBadRequest());
    }
}
