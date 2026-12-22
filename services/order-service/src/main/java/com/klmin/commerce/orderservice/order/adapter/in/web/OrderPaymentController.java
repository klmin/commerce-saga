package com.klmin.commerce.orderservice.order.adapter.in.web;

import com.klmin.commerce.orderservice.common.web.CurrentUserId;
import com.klmin.commerce.orderservice.order.application.port.in.SubmitPaymentUseCase;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/**
 * 결제 인증 받기 (ADR 0043). 결제창에서 인증이 끝나면 화면이 결제 인증 키와 금액을 보낸다.
 * 본인 주문만(남의 주문은 404). 접수되면 202(결과는 주문 상태·Saga 타임라인으로 본다), 같은 결제 인증을 이미 받았으면 200.
 * 409: 결제를 기다리는 주문이 아님(시간이 지나 취소됨 등)·다른 결제 인증을 이미 받음·금액이 다름 ({@code code} 로 구분)
 */
@RestController
@RequestMapping("/orders")
class OrderPaymentController {

    private final SubmitPaymentUseCase submitPaymentUseCase;

    OrderPaymentController(SubmitPaymentUseCase submitPaymentUseCase) {
        this.submitPaymentUseCase = submitPaymentUseCase;
    }

    @PostMapping("/{orderId}/payment")
    ResponseEntity<Void> submitPayment(@CurrentUserId UUID userId, @PathVariable UUID orderId,
                                       @Valid @RequestBody SubmitPaymentRequest request) {
        boolean accepted = submitPaymentUseCase.submitPayment(request.toCommand(orderId, userId));
        return ResponseEntity.status(accepted ? HttpStatus.ACCEPTED : HttpStatus.OK).build();
    }
}
