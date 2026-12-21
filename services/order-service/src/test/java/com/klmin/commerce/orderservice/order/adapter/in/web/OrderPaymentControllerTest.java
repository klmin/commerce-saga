package com.klmin.commerce.orderservice.order.adapter.in.web;

import com.klmin.commerce.orderservice.order.application.OrderNotFoundException;
import com.klmin.commerce.orderservice.order.application.port.in.SubmitPaymentCommand;
import com.klmin.commerce.orderservice.order.application.port.in.SubmitPaymentUseCase;
import com.klmin.commerce.orderservice.order.domain.PaymentConflictException;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.util.UUID;

import static com.klmin.commerce.orderservice.TestUserIds.uid;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** 결제 인증 받기 API (ADR 0043): 202 접수, 200 같은 결제 인증, 409 code, 400 본문 검사, 404 남의 주문 */
@Import(com.klmin.commerce.orderservice.common.config.SecurityConfig.class)
@WebMvcTest(OrderPaymentController.class)
class OrderPaymentControllerTest {

    private static final UUID ORDER_ID = UUID.fromString("01900000-0000-7000-8000-0000000000a1");

    @Autowired
    MockMvc mvc;

    @MockitoBean
    SubmitPaymentUseCase submitPaymentUseCase;

    private static MockHttpServletRequestBuilder submit(String body) {
        return post("/orders/{id}/payment", ORDER_ID)
                .with(jwt().jwt(j -> j.subject(uid(1).toString())))
                .contentType(MediaType.APPLICATION_JSON)
                .content(body);
    }

    @Test
    void accepted_202_withUserFromToken() throws Exception {
        SubmitPaymentCommand expected = new SubmitPaymentCommand(ORDER_ID, uid(1), "pk-1", 1_500L);
        given(submitPaymentUseCase.submitPayment(expected)).willReturn(true);

        mvc.perform(submit("""
                        {"paymentKey":"pk-1","amount":1500}
                        """))
                .andExpect(status().isAccepted());

        verify(submitPaymentUseCase).submitPayment(expected);
    }

    @Test
    void sameSubmissionAgain_200() throws Exception {
        given(submitPaymentUseCase.submitPayment(any())).willReturn(false);

        mvc.perform(submit("""
                        {"paymentKey":"pk-1","amount":1500}
                        """))
                .andExpect(status().isOk());
    }

    @Test
    void conflict_409_withCode() throws Exception {
        given(submitPaymentUseCase.submitPayment(any()))
                .willThrow(new PaymentConflictException(PaymentConflictException.Code.NOT_AWAITING_PAYMENT));

        mvc.perform(submit("""
                        {"paymentKey":"pk-1","amount":1500}
                        """))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.status").value(409))
                .andExpect(jsonPath("$.code").value("NOT_AWAITING_PAYMENT"));
    }

    @Test
    void amountMismatch_409_withCode() throws Exception {
        given(submitPaymentUseCase.submitPayment(any()))
                .willThrow(new PaymentConflictException(PaymentConflictException.Code.AMOUNT_MISMATCH));

        mvc.perform(submit("""
                        {"paymentKey":"pk-1","amount":1}
                        """))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("AMOUNT_MISMATCH"));
    }

    @Test
    void notOwned_404() throws Exception {
        given(submitPaymentUseCase.submitPayment(any())).willThrow(new OrderNotFoundException(ORDER_ID));

        mvc.perform(submit("""
                        {"paymentKey":"pk-1","amount":1500}
                        """))
                .andExpect(status().isNotFound());
    }

    @Test
    void invalidBody_400_withoutCallingUseCase() throws Exception {
        mvc.perform(submit("""
                        {"paymentKey":" ","amount":1500}
                        """))
                .andExpect(status().isBadRequest());
        mvc.perform(submit("""
                        {"paymentKey":"pk-1"}
                        """))
                .andExpect(status().isBadRequest());
        mvc.perform(submit("""
                        {"paymentKey":"pk-1","amount":0}
                        """))
                .andExpect(status().isBadRequest());
        mvc.perform(submit("{\"paymentKey\":\"" + "k".repeat(201) + "\",\"amount\":1500}"))
                .andExpect(status().isBadRequest());

        verify(submitPaymentUseCase, never()).submitPayment(any());
    }

    @Test
    void withoutToken_401() throws Exception {
        mvc.perform(post("/orders/{id}/payment", ORDER_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"paymentKey":"pk-1","amount":1500}
                                """))
                .andExpect(status().isUnauthorized());
    }
}
