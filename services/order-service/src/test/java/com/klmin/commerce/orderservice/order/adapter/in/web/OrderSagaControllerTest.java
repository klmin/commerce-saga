package com.klmin.commerce.orderservice.order.adapter.in.web;

import com.klmin.commerce.orderservice.order.application.SagaNotFoundException;
import com.klmin.commerce.orderservice.order.application.port.in.GetOrderQuery;
import com.klmin.commerce.orderservice.order.application.port.in.GetOrderSagaUseCase;
import com.klmin.commerce.orderservice.order.domain.Order;
import com.klmin.commerce.orderservice.order.domain.OrderLine;
import com.klmin.commerce.orderservice.order.domain.OrderSaga;
import com.klmin.commerce.orderservice.order.domain.Points;
import com.klmin.commerce.orderservice.order.domain.SagaEventType;
import com.klmin.commerce.orderservice.order.domain.UserId;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.Import;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static com.klmin.commerce.orderservice.TestProductIds.pid;
import static com.klmin.commerce.orderservice.TestUserIds.uid;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.mockito.BDDMockito.given;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@Import(com.klmin.commerce.orderservice.common.config.SecurityConfig.class)
@WebMvcTest(OrderSagaController.class)
class OrderSagaControllerTest {

    @Autowired
    MockMvc mvc;

    @MockitoBean
    GetOrderSagaUseCase getOrderSagaUseCase;

    @Test
    void getSaga_returnsStateAndTimeline() throws Exception {
        Instant t0 = Instant.parse("2026-11-22T00:00:00Z");
        Order order = Order.place(UUID.randomUUID(), UserId.of(uid(1)), List.of(OrderLine.of(pid(1), 1, 1_000L)), Points.ZERO, t0);
        OrderSaga saga = OrderSaga.start(order, t0);
        saga.handle(SagaEventType.STOCK_RESERVED, null, t0.plusSeconds(1));
        saga.submitPayment("pk-1", saga.paidAmount(), t0.plusSeconds(2));
        saga.handle(SagaEventType.PAYMENT_FAILED, "declined", t0.plusSeconds(3));
        given(getOrderSagaUseCase.getSaga(new GetOrderQuery(order.id(), uid(1)))).willReturn(saga);

        mvc.perform(get("/orders/{id}/saga", order.id()).with(jwt().jwt(j -> j.subject(uid(1).toString()))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.state").value("RELEASING_STOCK"))
                .andExpect(jsonPath("$.compensating").value(true))
                .andExpect(jsonPath("$.failureReason").value("declined"))
                .andExpect(jsonPath("$.history.length()").value(4))
                .andExpect(jsonPath("$.history[1].state").value("AWAITING_PAYMENT"))
                .andExpect(jsonPath("$.history[2].event").value(OrderSaga.PAYMENT_SUBMITTED))
                .andExpect(jsonPath("$.history[3].event").value("PAYMENT_FAILED"))
                .andExpect(jsonPath("$.paymentDueAt").isEmpty());
    }

    /** 결제 대기 중이면 결제 기한을 함께 준다 (ADR 0043) */
    @Test
    void getSaga_awaitingPayment_returnsDueTime() throws Exception {
        Instant t0 = Instant.parse("2026-11-22T00:00:00Z");
        Order order = Order.place(UUID.randomUUID(), UserId.of(uid(1)), List.of(OrderLine.of(pid(1), 1, 1_000L)), Points.ZERO, t0);
        OrderSaga saga = OrderSaga.start(order, t0);
        saga.handle(SagaEventType.STOCK_RESERVED, null, t0.plusSeconds(1));
        given(getOrderSagaUseCase.getSaga(new GetOrderQuery(order.id(), uid(1)))).willReturn(saga);
        given(getOrderSagaUseCase.awaitingPayment()).willReturn(Duration.ofMinutes(10));

        mvc.perform(get("/orders/{id}/saga", order.id()).with(jwt().jwt(j -> j.subject(uid(1).toString()))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.state").value("AWAITING_PAYMENT"))
                .andExpect(jsonPath("$.paymentDueAt").value("2026-11-22T00:10:01Z"));
    }

    @Test
    void getSaga_notFoundOrNotOwned_returns404() throws Exception {
        UUID id = UUID.randomUUID();
        given(getOrderSagaUseCase.getSaga(new GetOrderQuery(id, uid(2)))).willThrow(new SagaNotFoundException(id));

        mvc.perform(get("/orders/{id}/saga", id).with(jwt().jwt(j -> j.subject(uid(2).toString())))).andExpect(status().isNotFound());
    }

    @Test
    void getSaga_withoutToken_returns401() throws Exception {
        mvc.perform(get("/orders/{id}/saga", UUID.randomUUID())).andExpect(status().isUnauthorized());
    }
}
