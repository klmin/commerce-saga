package com.klmin.commerce.searchservice.product.adapter.in.web;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.klmin.commerce.searchservice.common.config.SecurityConfig;
import com.klmin.commerce.searchservice.common.error.DomainValidationException;
import com.klmin.commerce.searchservice.product.application.SearchStoreUnavailableException;
import com.klmin.commerce.searchservice.product.application.port.in.ProductSearchResult;
import com.klmin.commerce.searchservice.product.application.port.in.SearchProductsQuery;
import com.klmin.commerce.searchservice.product.application.port.in.SearchProductsUseCase;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@Import(SecurityConfig.class)
@WebMvcTest(SearchController.class)
class SearchControllerTest {

    private static final UUID ID = UUID.fromString("01900000-0000-7000-8000-000000000001");

    @Autowired
    MockMvc mvc;

    @MockitoBean
    SearchProductsUseCase searchProductsUseCase;

    @Test
    void search_isPublic_andPassesParameters() throws Exception {
        given(searchProductsUseCase.search(any()))
                .willReturn(new ProductSearchResult(
                        List.of(new ProductSearchResult.Item(
                                ID, "무선 키보드", "", 39_000, true, "digital", "/products/" + ID + "/images/seed.svg")),
                        1,
                        0,
                        20));

        mvc.perform(get("/search/products")
                        .param("q", "키보드")
                        .param("maxPrice", "50000")
                        .param("sort", "price-asc")
                        .param("category", "digital"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(1))
                .andExpect(jsonPath("$.items[0].id").value(ID.toString()))
                .andExpect(jsonPath("$.items[0].name").value("무선 키보드"))
                .andExpect(jsonPath("$.items[0].onSale").value(true))
                .andExpect(jsonPath("$.items[0].category").value("digital"))
                .andExpect(jsonPath("$.items[0].imagePath").value("/products/" + ID + "/images/seed.svg"));

        verify(searchProductsUseCase)
                .search(new SearchProductsQuery("키보드", null, 50_000L, true, "price-asc", 0, 20, "digital"));
    }

    // 품절 제외 조건과 결과의 inStock (ADR 0025). 기본은 품절도 보여 준다(inStockOnly=false)
    @Test
    void inStockOnly_isPassed_andInStockIsReturned() throws Exception {
        given(searchProductsUseCase.search(any()))
                .willReturn(new ProductSearchResult(
                        List.of(new ProductSearchResult.Item(ID, "무선 키보드", "", 39_000, true, null, null, true)),
                        1,
                        0,
                        20));

        mvc.perform(get("/search/products").param("inStockOnly", "true"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].inStock").value(true));
        verify(searchProductsUseCase).search(new SearchProductsQuery(null, null, null, true, null, 0, 20, null, true));

        mvc.perform(get("/search/products")).andExpect(status().isOk());
        verify(searchProductsUseCase).search(new SearchProductsQuery(null, null, null, true, null, 0, 20, null, false));
    }

    @Test
    void cursor_isPassed_andNextCursorIsReturned() throws Exception {
        given(searchProductsUseCase.search(any())).willReturn(new ProductSearchResult(List.of(), 30, 0, 24, "next"));

        mvc.perform(get("/search/products").param("size", "24").param("cursor", "now"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.nextCursor").value("next"));
        verify(searchProductsUseCase)
                .search(new SearchProductsQuery(null, null, null, true, null, 0, 24, null, false, "now"));
    }

    @Test
    void invalidCriteria_is400() throws Exception {
        given(searchProductsUseCase.search(any())).willThrow(new DomainValidationException("size 는 1~100 이어야 합니다"));

        mvc.perform(get("/search/products").param("size", "500")).andExpect(status().isBadRequest());
    }

    // 숫자·참거짓 자리에 다른 글자가 오면 어느 조건이 틀렸는지 한국어로 알린다
    @ParameterizedTest
    @ValueSource(strings = {"minPrice", "maxPrice", "page", "size", "onSaleOnly", "inStockOnly"})
    void wrongType_is400_inKorean(String name) throws Exception {
        mvc.perform(get("/search/products").param(name, "abc"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("입력값을 확인해 주세요."))
                .andExpect(jsonPath("$.errors[0].field").value(name))
                .andExpect(jsonPath("$.errors[0].message").value("형식이 올바르지 않습니다."));
        verifyNoInteractions(searchProductsUseCase);
    }

    @Test
    void storeDown_is503_withoutInternalDetail() throws Exception {
        given(searchProductsUseCase.search(any()))
                .willThrow(new SearchStoreUnavailableException("connection refused to es:9200", null));

        mvc.perform(get("/search/products"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.detail").value("검색을 잠시 사용할 수 없습니다."));
    }

    @Test
    void otherPaths_needToken() throws Exception {
        mvc.perform(get("/actuator/env")).andExpect(status().isUnauthorized());
    }
}
