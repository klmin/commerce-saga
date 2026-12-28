package com.klmin.commerce.contract;

/**
 * 토픽 이름.
 * <ul>
 *   <li>{@code <서비스>.command}: 그 서비스가 받는 커맨드. 수신 서비스 소유, 그 서비스만 구독</li>
 *   <li>{@code <서비스>.reply}: 커맨드에 대한 응답. 오케스트레이터(order-service)만 구독</li>
 *   <li>{@code <서비스>.events}: 발행 서비스가 알리는 사실. 누구나 구독</li>
 * </ul>
 * 메시지 키는 주문 관련 메시지는 orderId (주문 단위 순서 보장), auth.events 는 userId, inventory.events·review.events·sales.events 는 상품 id.
 * 처리할 수 없는 메시지는 소비자가 {@code <토픽>.DLT} 로 옮긴다.
 */
public final class Topics {

    public static final String INVENTORY_COMMAND = "inventory.command";
    public static final String INVENTORY_REPLY = "inventory.reply";
    public static final String POINT_COMMAND = "point.command";
    public static final String POINT_REPLY = "point.reply";
    public static final String PAYMENT_COMMAND = "payment.command";
    public static final String PAYMENT_REPLY = "payment.reply";
    /** 환불 시작·완료·실패 (ADR 0045) */
    public static final String PAYMENT_EVENTS = "payment.events";

    public static final String COUPON_COMMAND = "coupon.command";
    public static final String COUPON_REPLY = "coupon.reply";
    public static final String ORDER_EVENTS = "order.events";
    /** 회원 이벤트. 키는 userId (주문과 상관없는 사용자 단위 사실) */
    public static final String AUTH_EVENTS = "auth.events";
    /** 재고 이벤트(살 수 있음 ↔ 품절 전환, ADR 0025). 키는 상품 id (주문과 상관없는 상품 단위 사실) */
    public static final String INVENTORY_EVENTS = "inventory.events";

    /** 리뷰 이벤트(상품 평점 합계 변경, ADR 0054). order-service 의 review 기능이 낸다. 키는 상품 id */
    public static final String REVIEW_EVENTS = "review.events";

    /** 판매 이벤트(상품의 최근 판매 수량 변경, ADR 0064). order-service 가 낸다. 키는 상품 id */
    public static final String SALES_EVENTS = "sales.events";

    private Topics() {}
}
