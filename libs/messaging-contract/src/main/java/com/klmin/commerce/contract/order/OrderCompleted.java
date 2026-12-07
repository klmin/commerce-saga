package com.klmin.commerce.contract.order;

import java.util.UUID;

/**
 * 이벤트(order.events): 주문이 완료됐다 (재고 예약·쿠폰 사용·포인트 차감·결제 모두 성공).
 * 받는 쪽: inventory(예약 재고 확정), notification 등. 발행자는 누가 받는지 모른다.
 *
 * @param paidAmount     totalAmount - couponDiscount - pointAmount
 * @param couponDiscount 쿠폰 할인액 (ADR 0028, 추가한 필드). 이 필드가 없는 옛 메시지도 읽혀야 하므로 {@code Long} 으로
 *                       받고(없으면 null) 생성할 때 0 으로 맞춘다 (OrderCancelled.afterCompletion 과 같은 이유)
 */
public record OrderCompleted(UUID orderId, UUID userId, long totalAmount, long pointAmount, long paidAmount,
                             Long couponDiscount) {

    public static final String TYPE = "OrderCompleted";

    public OrderCompleted {
        couponDiscount = couponDiscount == null ? 0L : couponDiscount;
    }

    /** 쿠폰 없는 주문 */
    public OrderCompleted(UUID orderId, UUID userId, long totalAmount, long pointAmount, long paidAmount) {
        this(orderId, userId, totalAmount, pointAmount, paidAmount, 0L);
    }
}
