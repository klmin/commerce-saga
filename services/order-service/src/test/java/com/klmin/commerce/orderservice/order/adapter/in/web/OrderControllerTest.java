package com.klmin.commerce.orderservice.order.adapter.in.web;

import com.klmin.commerce.orderservice.order.application.IdempotencyKeyReusedException;
import com.klmin.commerce.orderservice.order.application.OrderPriceChangedException;
import com.klmin.commerce.orderservice.order.application.ProductCatalogUnavailableException;
import com.klmin.commerce.orderservice.order.application.OrderNotFoundException;
import com.klmin.commerce.orderservice.order.application.port.in.CancelOrderCommand;
import com.klmin.commerce.orderservice.order.application.port.in.CancelOrderResult;
import com.klmin.commerce.orderservice.order.application.port.in.CancelOrderUseCase;
import com.klmin.commerce.orderservice.order.application.port.in.GetOrderQuery;
import com.klmin.commerce.orderservice.order.application.port.in.GetOrderRefundsUseCase;
import com.klmin.commerce.orderservice.order.application.port.in.GetOrderUseCase;
import com.klmin.commerce.orderservice.order.application.port.in.ListMyOrdersQuery;
import com.klmin.commerce.orderservice.order.application.port.in.ListMyOrdersUseCase;
import com.klmin.commerce.orderservice.order.application.port.in.OrderRefundResult;
import com.klmin.commerce.orderservice.order.application.port.in.OrderSummaryResult;
import com.klmin.commerce.orderservice.order.application.port.in.PlaceOrderCommand;
import com.klmin.commerce.orderservice.order.application.port.in.PlaceOrderResult;
import com.klmin.commerce.orderservice.order.application.port.in.PlaceOrderUseCase;
import com.klmin.commerce.orderservice.order.application.port.in.RequestPartialCancelCommand;
import com.klmin.commerce.orderservice.order.application.port.in.RequestPartialCancelResult;
import com.klmin.commerce.orderservice.order.application.port.in.RequestPartialCancelUseCase;
import com.klmin.commerce.orderservice.common.error.DomainValidationException;
import com.klmin.commerce.orderservice.order.domain.CancellationConflictException;
import com.klmin.commerce.orderservice.order.domain.Order;
import com.klmin.commerce.orderservice.order.domain.OrderLine;
import com.klmin.commerce.orderservice.order.domain.Points;
import com.klmin.commerce.orderservice.order.domain.ProductId;
import com.klmin.commerce.orderservice.order.domain.RefundStatus;
import com.klmin.commerce.orderservice.order.domain.UserId;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.Import;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static com.klmin.commerce.orderservice.TestProductIds.pid;
import static com.klmin.commerce.orderservice.TestUserIds.uid;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@Import(com.klmin.commerce.orderservice.common.config.SecurityConfig.class)
@WebMvcTest(OrderController.class)
class OrderControllerTest {

    private static final String VALID_BODY = """
            {"lines":[{"productId":"01900000-0000-7000-8000-000000000010","quantity":2,"unitPrice":1000}]}
            """;

    @Autowired
    MockMvc mvc;

    @MockitoBean
    PlaceOrderUseCase placeOrderUseCase;

    @MockitoBean
    GetOrderUseCase getOrderUseCase;

    @MockitoBean
    GetOrderRefundsUseCase getOrderRefundsUseCase;

    @MockitoBean
    ListMyOrdersUseCase listMyOrdersUseCase;

    @MockitoBean
    CancelOrderUseCase cancelOrderUseCase;

    @MockitoBean
    RequestPartialCancelUseCase partialCancelUseCase;

    private static Order order(UUID userId) {
        return Order.place(UUID.randomUUID(), UserId.of(userId), List.of(OrderLine.of(pid(10), 2, 1_000L)), Points.ZERO,
                Instant.parse("2026-11-22T00:00:00Z"));
    }

    @Test
    void placeOrder_priceChanged_409_withCurrentPrices() throws Exception {
        given(placeOrderUseCase.placeOrder(any())).willThrow(new OrderPriceChangedException(
                List.of(new OrderPriceChangedException.CurrentPrice(pid(10), 1_200L))));

        mvc.perform(post("/orders").with(jwt().jwt(j -> j.subject(uid(7).toString())))
                        .contentType(MediaType.APPLICATION_JSON).content(VALID_BODY))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.status").value(409))
                .andExpect(jsonPath("$.currentPrices[0].productId").value(pid(10).toString()))
                .andExpect(jsonPath("$.currentPrices[0].price").value(1200));
    }

    // 주문 전 재고 확인에서 모자람 (ADR 0025): 409 + 모자란 상품과 지금 가용 수량
    @Test
    void placeOrder_outOfStock_409_withShortages() throws Exception {
        given(placeOrderUseCase.placeOrder(any())).willThrow(new com.klmin.commerce.orderservice.order.application
                .OutOfStockException(List.of(new com.klmin.commerce.orderservice.order.application
                        .OutOfStockException.Shortage(pid(10), 2, 0))));

        mvc.perform(post("/orders").with(jwt().jwt(j -> j.subject(uid(7).toString())))
                        .contentType(MediaType.APPLICATION_JSON).content(VALID_BODY))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.insufficientStock[0].productId").value(pid(10).toString()))
                .andExpect(jsonPath("$.insufficientStock[0].requested").value(2))
                .andExpect(jsonPath("$.insufficientStock[0].available").value(0))
                .andExpect(jsonPath("$.currentPrices").doesNotExist());
    }

    @Test
    void placeOrder_productServiceDown_503_withoutInternalCause() throws Exception {
        given(placeOrderUseCase.placeOrder(any())).willThrow(
                new ProductCatalogUnavailableException(new RuntimeException("Connection refused: product-service")));

        mvc.perform(post("/orders").with(jwt().jwt(j -> j.subject(uid(7).toString())))
                        .contentType(MediaType.APPLICATION_JSON).content(VALID_BODY))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.detail").value(org.hamcrest.Matchers.not(
                        org.hamcrest.Matchers.containsString("Connection refused"))));
    }

    @Test
    void placeOrder_returns201WithLocation() throws Exception {
        Order order = order(uid(7));
        given(placeOrderUseCase.placeOrder(new PlaceOrderCommand(uid(7),
                List.of(new PlaceOrderCommand.Line(pid(10), 2, 1_000L)), 0L))).willReturn(new PlaceOrderResult(order, true));

        mvc.perform(post("/orders").with(jwt().jwt(j -> j.subject(uid(7).toString())))
                        .contentType(MediaType.APPLICATION_JSON).content(VALID_BODY))
                .andExpect(status().isCreated())
                .andExpect(header().string("Location", "/orders/" + order.id()))
                .andExpect(jsonPath("$.orderId").value(order.id().toString()))
                .andExpect(jsonPath("$.status").value("PENDING"))
                .andExpect(jsonPath("$.totalAmount").value(2000))
                .andExpect(jsonPath("$.paidAmount").value(2000));
    }

    @Test
    void placeOrder_withPoints_passesPointAmount() throws Exception {
        Order order = order(uid(7));
        given(placeOrderUseCase.placeOrder(new PlaceOrderCommand(uid(7),
                List.of(new PlaceOrderCommand.Line(pid(10), 2, 1_000L)), 500L))).willReturn(new PlaceOrderResult(order, true));

        mvc.perform(post("/orders").with(jwt().jwt(j -> j.subject(uid(7).toString())))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"lines":[{"productId":"01900000-0000-7000-8000-000000000010","quantity":2,"unitPrice":1000}],"pointAmount":500}
                                """))
                .andExpect(status().isCreated());

        mvc.perform(post("/orders").with(jwt().jwt(j -> j.subject(uid(7).toString())))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"lines":[{"productId":"01900000-0000-7000-8000-000000000010","quantity":2,"unitPrice":1000}],"pointAmount":-1}
                                """))
                .andExpect(status().isBadRequest());
    }

    // 쿠폰 (ADR 0028): 쿠폰 id·할인액을 커맨드로 넘기고, 응답에 할인액·줄 할인 몫
    @Test
    void placeOrder_withCoupon_passesCoupon_andRespondsWithDiscount() throws Exception {
        UUID coupon = UUID.fromString("01900000-0000-7000-8009-000000000001");
        Order order = Order.place(UUID.randomUUID(), UserId.of(uid(7)), List.of(OrderLine.of(pid(10), 2, 1_000L)),
                Points.ZERO, coupon, com.klmin.commerce.orderservice.order.domain.Money.of(300L),
                Instant.parse("2026-11-22T00:00:00Z"));
        given(placeOrderUseCase.placeOrder(new PlaceOrderCommand(uid(7),
                List.of(new PlaceOrderCommand.Line(pid(10), 2, 1_000L)), 0L, null, false, coupon, 300L)))
                .willReturn(new PlaceOrderResult(order, true));

        mvc.perform(post("/orders").with(jwt().jwt(j -> j.subject(uid(7).toString())))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"lines":[{"productId":"01900000-0000-7000-8000-000000000010","quantity":2,"unitPrice":1000}],
                                 "userCouponId":"01900000-0000-7000-8009-000000000001","couponDiscount":300}
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.couponDiscount").value(300))
                .andExpect(jsonPath("$.userCouponId").value(coupon.toString()))
                .andExpect(jsonPath("$.paidAmount").value(1700))
                .andExpect(jsonPath("$.lines[0].discountShare").value(300));

        mvc.perform(post("/orders").with(jwt().jwt(j -> j.subject(uid(7).toString())))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"lines":[{"productId":"01900000-0000-7000-8000-000000000010","quantity":2,"unitPrice":1000}],
                                 "userCouponId":"01900000-0000-7000-8009-000000000001","couponDiscount":0}
                                """))
                .andExpect(status().isBadRequest());
    }

    @Test
    void placeOrder_withoutToken_returns401() throws Exception {
        mvc.perform(post("/orders").contentType(MediaType.APPLICATION_JSON).content(VALID_BODY))
                .andExpect(status().isUnauthorized());

        verify(placeOrderUseCase, never()).placeOrder(any());
    }

    @Test
    void placeOrder_withInvalidBody_returns400ProblemDetail() throws Exception {
        mvc.perform(post("/orders").with(jwt().jwt(j -> j.subject(uid(7).toString())))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"lines":[{"productId":"01900000-0000-7000-8000-000000000010","quantity":0,"unitPrice":1000}]}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors").isArray());

        mvc.perform(post("/orders").with(jwt().jwt(j -> j.subject(uid(7).toString())))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"lines\":[]}"))
                .andExpect(status().isBadRequest());

        // 금액 오버플로가 나는 단가는 500 이 아니라 400
        mvc.perform(post("/orders").with(jwt().jwt(j -> j.subject(uid(7).toString())))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"lines":[{"productId":"01900000-0000-7000-8000-000000000010","quantity":2,"unitPrice":9223372036854775807}]}
                                """))
                .andExpect(status().isBadRequest());

        // 상품 id 가 UUID 형식이 아니면 400
        mvc.perform(post("/orders").with(jwt().jwt(j -> j.subject(uid(7).toString())))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"lines":[{"productId":10,"quantity":2,"unitPrice":1000}]}
                                """))
                .andExpect(status().isBadRequest());
    }

    @Test
    void getOrder_returnsOrder() throws Exception {
        Order order = order(uid(7));
        given(getOrderUseCase.getOrder(new GetOrderQuery(order.id(), uid(7)))).willReturn(order);

        mvc.perform(get("/orders/{id}", order.id()).with(jwt().jwt(j -> j.subject(uid(7).toString()))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.orderId").value(order.id().toString()))
                .andExpect(jsonPath("$.userId").value(uid(7).toString()));
    }

    // 환불 상태 (ADR 0045): 목록으로 싣고, 취소 건에는 그 취소 건의 상태를 붙인다. PG 거절 사유는 내보내지 않는다
    @Test
    void getOrder_returnsRefunds_andStatusPerCancellation() throws Exception {
        Instant t0 = Instant.parse("2026-11-22T00:00:00Z");
        Order order = Order.place(UUID.randomUUID(), UserId.of(uid(7)),
                List.of(OrderLine.of(pid(10), 2, 1_000L), OrderLine.of(pid(11), 1, 500L)), Points.ZERO, t0);
        order.complete(t0);
        UUID cancellationId = UUID.randomUUID();
        order.requestPartialCancel(cancellationId, List.of(ProductId.of(pid(10))), "변심", t0.plusSeconds(60),
                Duration.ofDays(7));
        GetOrderQuery query = new GetOrderQuery(order.id(), uid(7));
        given(getOrderUseCase.getOrder(query)).willReturn(order);
        given(getOrderRefundsUseCase.getRefunds(query)).willReturn(List.of(
                new OrderRefundResult(cancellationId, 2_000L, RefundStatus.FAILED, t0.plusSeconds(90))));

        mvc.perform(get("/orders/{id}", order.id()).with(jwt().jwt(j -> j.subject(uid(7).toString()))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.cancellations[0].refundStatus").value("FAILED"))
                .andExpect(jsonPath("$.refunds.length()").value(1))
                .andExpect(jsonPath("$.refunds[0].cancellationId").value(cancellationId.toString()))
                .andExpect(jsonPath("$.refunds[0].amount").value(2_000))
                .andExpect(jsonPath("$.refunds[0].status").value("FAILED"))
                .andExpect(jsonPath("$.refunds[0].reason").doesNotExist());
    }

    @Test
    void getOrder_notFoundOrNotOwned_returns404() throws Exception {
        UUID id = UUID.randomUUID();
        given(getOrderUseCase.getOrder(new GetOrderQuery(id, uid(8)))).willThrow(new OrderNotFoundException(id));

        mvc.perform(get("/orders/{id}", id).with(jwt().jwt(j -> j.subject(uid(8).toString()))))
                .andExpect(status().isNotFound());
    }

    // 주문 취소 (ADR 0020): 접수되면 202, 이미 취소된 주문이면 200, 남의 주문은 404
    @Test
    void cancelOrder_acceptedReturns202_cancelledReturns200_notOwnedReturns404() throws Exception {
        Order order = order(uid(7));
        UUID notMine = UUID.randomUUID();
        given(cancelOrderUseCase.cancelOrder(new CancelOrderCommand(order.id(), uid(7))))
                .willReturn(new CancelOrderResult(order, true), new CancelOrderResult(order, false));
        given(cancelOrderUseCase.cancelOrder(new CancelOrderCommand(notMine, uid(7))))
                .willThrow(new OrderNotFoundException(notMine));

        mvc.perform(post("/orders/{id}/cancel", order.id()).with(jwt().jwt(j -> j.subject(uid(7).toString()))))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.orderId").value(order.id().toString()));
        mvc.perform(post("/orders/{id}/cancel", order.id()).with(jwt().jwt(j -> j.subject(uid(7).toString()))))
                .andExpect(status().isOk());
        mvc.perform(post("/orders/{id}/cancel", notMine).with(jwt().jwt(j -> j.subject(uid(7).toString()))))
                .andExpect(status().isNotFound());
        mvc.perform(post("/orders/{id}/cancel", order.id())).andExpect(status().isUnauthorized());
    }

    // 부분 취소 (ADR 0024): 202 + 취소 건 id, 줄·취소 건·기한이 응답에 실린다
    @Test
    void requestPartialCancel_returns202_withCancellationAndReturnableUntil() throws Exception {
        Instant t0 = Instant.parse("2026-11-22T00:00:00Z");
        Order order = Order.place(UUID.randomUUID(), UserId.of(uid(7)),
                List.of(OrderLine.of(pid(10), 2, 1_000L), OrderLine.of(pid(11), 1, 500L)), Points.of(1_000L), t0);
        order.complete(t0);
        UUID cancellationId = UUID.randomUUID();
        order.requestPartialCancel(cancellationId, List.of(ProductId.of(pid(10))), "변심", t0.plusSeconds(60),
                Duration.ofDays(7));
        given(partialCancelUseCase.returnWindow()).willReturn(Duration.ofDays(7));
        given(partialCancelUseCase.requestPartialCancel(
                new RequestPartialCancelCommand(order.id(), uid(7), List.of(pid(10)), "변심")))
                .willReturn(new RequestPartialCancelResult(order, cancellationId));

        mvc.perform(post("/orders/{id}/cancellations", order.id())
                        .with(jwt().jwt(j -> j.subject(uid(7).toString())))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"productIds\":[\"" + pid(10) + "\"],\"reason\":\"변심\"}"))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.cancellationId").value(cancellationId.toString()))
                .andExpect(jsonPath("$.order.orderId").value(order.id().toString()))
                .andExpect(jsonPath("$.order.lines[0].cancelled").value(true))
                .andExpect(jsonPath("$.order.lines[0].cancellationId").value(cancellationId.toString()))
                .andExpect(jsonPath("$.order.lines[1].cancelled").value(false))
                .andExpect(jsonPath("$.order.cancellations[0].productIds[0]").value(pid(10).toString()))
                .andExpect(jsonPath("$.order.cancellations[0].refundAmount").value(1_500))
                .andExpect(jsonPath("$.order.cancellations[0].refundPoint").value(500))
                .andExpect(jsonPath("$.order.cancellations[0].status").value("REQUESTED"))
                .andExpect(jsonPath("$.order.returnableUntil").value("2026-11-29T00:00:00Z"));
    }

    @Test
    void requestPartialCancel_invalidBody_400_notOwned_404_conflict_409() throws Exception {
        UUID orderId = UUID.randomUUID();
        // 빈 목록·본문 없음·UUID 아님은 Bean Validation·역직렬화에서 400
        for (String body : List.of("{\"productIds\":[]}", "{}", "{\"productIds\":[\"x\"]}", "{\"productIds\":[null]}")) {
            mvc.perform(post("/orders/{id}/cancellations", orderId)
                            .with(jwt().jwt(j -> j.subject(uid(7).toString())))
                            .contentType(MediaType.APPLICATION_JSON).content(body))
                    .andExpect(status().isBadRequest());
        }
        verify(partialCancelUseCase, never()).requestPartialCancel(any());

        given(partialCancelUseCase.requestPartialCancel(any()))
                .willThrow(new DomainValidationException("product not in order"))
                .willThrow(new OrderNotFoundException(orderId))
                .willThrow(new CancellationConflictException(CancellationConflictException.Code.RETURN_WINDOW_EXPIRED));
        String body = "{\"productIds\":[\"" + pid(10) + "\"]}";
        mvc.perform(post("/orders/{id}/cancellations", orderId).with(jwt().jwt(j -> j.subject(uid(7).toString())))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isBadRequest());
        mvc.perform(post("/orders/{id}/cancellations", orderId).with(jwt().jwt(j -> j.subject(uid(7).toString())))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isNotFound());
        mvc.perform(post("/orders/{id}/cancellations", orderId).with(jwt().jwt(j -> j.subject(uid(7).toString())))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("RETURN_WINDOW_EXPIRED"));
        mvc.perform(post("/orders/{id}/cancellations", orderId)
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void placeOrder_withIdempotencyKey_passesKey_andReplayReturns200() throws Exception {
        Order order = order(uid(7));
        PlaceOrderCommand command = new PlaceOrderCommand(uid(7),
                List.of(new PlaceOrderCommand.Line(pid(10), 2, 1_000L)), 0L, "key-1");
        given(placeOrderUseCase.placeOrder(command))
                .willReturn(new PlaceOrderResult(order, true), new PlaceOrderResult(order, false));

        mvc.perform(post("/orders").with(jwt().jwt(j -> j.subject(uid(7).toString()))).header("Idempotency-Key", "key-1")
                        .contentType(MediaType.APPLICATION_JSON).content(VALID_BODY))
                .andExpect(status().isCreated())
                .andExpect(header().doesNotExist("Idempotent-Replayed"));

        mvc.perform(post("/orders").with(jwt().jwt(j -> j.subject(uid(7).toString()))).header("Idempotency-Key", "key-1")
                        .contentType(MediaType.APPLICATION_JSON).content(VALID_BODY))
                .andExpect(status().isOk())
                .andExpect(header().string("Location", "/orders/" + order.id()))
                .andExpect(header().string("Idempotent-Replayed", "true"))
                .andExpect(jsonPath("$.orderId").value(order.id().toString()));
    }

    @Test
    void placeOrder_keyReusedWithDifferentBody_returns422() throws Exception {
        given(placeOrderUseCase.placeOrder(any())).willThrow(new IdempotencyKeyReusedException());

        mvc.perform(post("/orders").with(jwt().jwt(j -> j.subject(uid(7).toString()))).header("Idempotency-Key", "key-1")
                        .contentType(MediaType.APPLICATION_JSON).content(VALID_BODY))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.status").value(422));
    }

    @Test
    void placeOrder_invalidIdempotencyKey_returns400() throws Exception {
        mvc.perform(post("/orders").with(jwt().jwt(j -> j.subject(uid(7).toString()))).header("Idempotency-Key", "x".repeat(101))
                        .contentType(MediaType.APPLICATION_JSON).content(VALID_BODY))
                .andExpect(status().isBadRequest());

        verify(placeOrderUseCase, never()).placeOrder(any());
    }

    @Test
    void myOrders_usesTokenSubject_andCursor() throws Exception {
        UUID before = UUID.randomUUID();
        OrderSummaryResult summary = new OrderSummaryResult(UUID.randomUUID(), "COMPLETED", 2_000L, 500L, null,
                List.of(new OrderSummaryResult.Line(pid(10), 2, 1_000L)),
                Instant.parse("2026-11-22T00:00:00Z"), Instant.parse("2026-11-22T00:00:01Z"));
        given(listMyOrdersUseCase.listMyOrders(new ListMyOrdersQuery(uid(7), before, 10))).willReturn(List.of(summary));

        mvc.perform(get("/orders").param("before", before.toString()).param("size", "10")
                        .with(jwt().jwt(j -> j.subject(uid(7).toString()))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].orderId").value(summary.orderId().toString()))
                .andExpect(jsonPath("$[0].paidAmount").value(1500))
                .andExpect(jsonPath("$[0].awaitingPayment").value(false))
                .andExpect(jsonPath("$[0].lines[0].productId").value(pid(10).toString()));
    }

    @Test
    void myOrders_defaultsAndValidation() throws Exception {
        given(listMyOrdersUseCase.listMyOrders(new ListMyOrdersQuery(uid(7), null, 20))).willReturn(List.of());

        mvc.perform(get("/orders").with(jwt().jwt(j -> j.subject(uid(7).toString()))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$").isEmpty());
        mvc.perform(get("/orders").param("size", "51").with(jwt().jwt(j -> j.subject(uid(7).toString()))))
                .andExpect(status().isBadRequest());
        mvc.perform(get("/orders").param("before", "not-a-uuid").with(jwt().jwt(j -> j.subject(uid(7).toString()))))
                .andExpect(status().isBadRequest());
        mvc.perform(get("/orders"))
                .andExpect(status().isUnauthorized());
    }
}
