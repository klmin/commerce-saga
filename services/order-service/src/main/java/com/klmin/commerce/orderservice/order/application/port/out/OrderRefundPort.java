package com.klmin.commerce.orderservice.order.application.port.out;

import com.klmin.commerce.orderservice.order.application.port.in.OrderRefundResult;
import com.klmin.commerce.orderservice.order.application.port.in.RecordRefundCommand;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** 환불 읽기 모델 (order_refunds, ADR 0045) */
public interface OrderRefundPort {

    /** 없으면 만들고 있으면 덮어쓴다. 이미 REFUNDED 면 그대로 두고 false */
    boolean record(RecordRefundCommand refund, Instant now);

    /** 주문의 주인이 userId 일 때만 돌려준다 */
    List<OrderRefundResult> findByOrder(UUID orderId, UUID userId);
}
