package com.klmin.commerce.orderservice.order.application.port.in;

import java.util.List;

public interface GetOrderRefundsUseCase {

    /** 본인 주문의 환불 목록. 환불이 없거나 다른 사용자의 주문이면 빈 목록 */
    List<OrderRefundResult> getRefunds(GetOrderQuery query);
}
