package com.klmin.commerce.orderservice.order.application.port.in;

import com.klmin.commerce.orderservice.order.domain.OrderSaga;

import java.time.Duration;

/**
 * 주문 Saga 진행 상태 조회. 본인 주문만 볼 수 있다 (없거나 남의 주문이면 SagaNotFoundException, 존재 여부를 숨김).
 * 관리자 전체 조회는 4단계(ADMIN 역할)에서 추가한다.
 */
public interface GetOrderSagaUseCase {

    OrderSaga getSaga(GetOrderQuery query);

    /** 사용자의 결제 인증을 기다리는 시간 (ADR 0043) */
    Duration awaitingPayment();
}
