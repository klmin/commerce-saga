package com.klmin.commerce.orderservice.order.application.port.out;

import com.klmin.commerce.orderservice.order.domain.Money;
import com.klmin.commerce.orderservice.order.domain.Order;
import com.klmin.commerce.orderservice.order.domain.Points;
import com.klmin.commerce.orderservice.order.domain.ProductId;
import com.klmin.commerce.orderservice.order.domain.UserId;

import java.util.List;
import java.util.UUID;

/** 참여 서비스에 커맨드를 보낸다. 구현은 outbox 저장이라 호출한 트랜잭션과 함께 커밋된다 */
public interface SagaCommandPort {

    void reserveStock(Order order);

    void releaseStock(UUID orderId);

    /** 완료 후 취소: 팔린 재고를 다시 들인다 (ADR 0020) */
    void returnStock(UUID orderId);

    void usePoint(UUID orderId, UserId userId, Points amount);

    void refundPoint(UUID orderId);

    /** 쿠폰 사용 (ADR 0028): 주문의 쿠폰·할인액·총액을 싣는다 */
    void useCoupon(Order order);

    /** 이 주문에 쓴 쿠폰을 돌려줌 (보상, 완료 후 전체 취소, ADR 0028) */
    void restoreCoupon(UUID orderId);

    void pay(UUID orderId, UserId userId, Money amount, String paymentKey);

    /** 결제 취소 (결제 결과를 끝내 못 받아 포기). 승인됐으면 결제 서비스가 환불한다 */
    void cancelPayment(UUID orderId, UserId userId, Money amount);

    /** 부분 취소: 취소 건만큼 결제를 부분 환불 (ADR 0024) */
    void refundPaymentPartially(UUID orderId, UUID cancellationId, Money amount);

    /** 부분 취소: 취소 건만큼 포인트를 돌려줌 (ADR 0024) */
    void refundPointPartially(UUID orderId, UUID cancellationId, Points amount);

    /** 부분 취소: 취소 건의 줄을 가용 재고로 다시 들임 (ADR 0024) */
    void returnStockLines(UUID orderId, UUID cancellationId, List<ProductId> productIds);
}
