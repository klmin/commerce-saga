package com.klmin.commerce.notificationservice.restock.adapter.in.web;

import com.klmin.commerce.notificationservice.SecurityConfig;
import com.klmin.commerce.notificationservice.restock.application.RestockSubscriptionRejectedException;
import com.klmin.commerce.notificationservice.restock.application.RestockSubscriptionRejectedException.Reason;
import com.klmin.commerce.notificationservice.restock.application.port.in.RestockSubscriptionUseCase;
import com.klmin.commerce.notificationservice.restock.application.port.in.RestockSubscriptionUseCase.SubscribeResult;
import com.klmin.commerce.notificationservice.restock.application.port.in.RestockSubscriptionUseCase.Subscription;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@Import(SecurityConfig.class)
@WebMvcTest(RestockSubscriptionController.class)
class RestockSubscriptionControllerTest {

    private static final UUID USER = UUID.fromString("01900000-0000-7000-8001-000000000001");
    private static final UUID PRODUCT = UUID.fromString("01900000-0000-7000-8000-000000000005");
    private static final Instant AT = Instant.parse("2026-12-03T00:00:00Z");

    @Autowired
    MockMvc mvc;

    @MockitoBean
    RestockSubscriptionUseCase useCase;

    // 사용자는 토큰 sub. 새로 신청하면 201, 이미 있으면 200
    @Test
    void subscribe_userFromToken_201ThenExisting200() throws Exception {
        given(useCase.subscribe(USER, PRODUCT))
                .willReturn(new SubscribeResult(new Subscription(PRODUCT, AT), true))
                .willReturn(new SubscribeResult(new Subscription(PRODUCT, AT), false));

        mvc.perform(post("/notifications/restock-subscriptions").with(jwt().jwt(j -> j.subject(USER.toString())))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"productId\":\"" + PRODUCT + "\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.productId").value(PRODUCT.toString()));
        mvc.perform(post("/notifications/restock-subscriptions").with(jwt().jwt(j -> j.subject(USER.toString())))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"productId\":\"" + PRODUCT + "\"}"))
                .andExpect(status().isOk());
    }

    @Test
    void subscribe_alreadyInStock_409WithReason() throws Exception {
        given(useCase.subscribe(USER, PRODUCT)).willThrow(
                new RestockSubscriptionRejectedException(Reason.ALREADY_IN_STOCK, "이미 구매할 수 있는 상품입니다."));

        mvc.perform(post("/notifications/restock-subscriptions").with(jwt().jwt(j -> j.subject(USER.toString())))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"productId\":\"" + PRODUCT + "\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.reason").value("ALREADY_IN_STOCK"))
                .andExpect(jsonPath("$.detail").value("이미 구매할 수 있는 상품입니다."));
    }

    @Test
    void subscribe_invalidBody_400_andNoTokenIs401() throws Exception {
        mvc.perform(post("/notifications/restock-subscriptions").with(jwt().jwt(j -> j.subject(USER.toString())))
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest());
        mvc.perform(post("/notifications/restock-subscriptions")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"productId\":\"" + PRODUCT + "\"}"))
                .andExpect(status().isUnauthorized());
        verifyNoInteractions(useCase);
    }

    @Test
    void cancel_204_andList() throws Exception {
        given(useCase.mySubscriptions(USER)).willReturn(List.of(new Subscription(PRODUCT, AT)));

        mvc.perform(delete("/notifications/restock-subscriptions/" + PRODUCT)
                        .with(jwt().jwt(j -> j.subject(USER.toString()))))
                .andExpect(status().isNoContent());
        verify(useCase).cancel(USER, PRODUCT);

        mvc.perform(get("/notifications/restock-subscriptions/me").with(jwt().jwt(j -> j.subject(USER.toString()))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].productId").value(PRODUCT.toString()));
    }
}
