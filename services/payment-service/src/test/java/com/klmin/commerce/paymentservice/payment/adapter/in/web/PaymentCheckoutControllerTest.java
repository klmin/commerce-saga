package com.klmin.commerce.paymentservice.payment.adapter.in.web;

import com.klmin.commerce.paymentservice.common.config.SecurityConfig;
import com.klmin.commerce.paymentservice.payment.application.port.in.GetCheckoutConfigUseCase;
import com.klmin.commerce.paymentservice.payment.application.port.in.GetCheckoutConfigUseCase.CheckoutConfig;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import static org.mockito.BDDMockito.given;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@Import(SecurityConfig.class)
@WebMvcTest(PaymentCheckoutController.class)
class PaymentCheckoutControllerTest {

    @Autowired
    MockMvc mvc;

    @MockitoBean
    GetCheckoutConfigUseCase useCase;

    @Test
    void returnsGatewayAndClientKey_forLoggedInUser() throws Exception {
        given(useCase.checkoutConfig()).willReturn(new CheckoutConfig("toss", "test_gck_dummy"));

        mvc.perform(get("/payments/checkout").with(jwt().jwt(j -> j.subject("01900000-0000-7000-8001-000000000001"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.gateway").value("toss"))
                .andExpect(jsonPath("$.clientKey").value("test_gck_dummy"));
    }

    @Test
    void requiresLogin() throws Exception {
        mvc.perform(get("/payments/checkout")).andExpect(status().isUnauthorized());
    }
}
