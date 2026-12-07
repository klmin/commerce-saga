package com.klmin.commerce.orderservice.order.application;

import com.klmin.commerce.orderservice.common.error.ConflictException;

import java.util.Map;

/**
 * 주문 전 확인에서 고른 쿠폰을 이 주문에 쓸 수 없음 (409, ADR 0030). 주문은 만들지 않았고 Idempotency-Key 도 남기지 않았다.
 * 응답의 {@code couponRejection} 은 Saga 쿠폰 단계의 실패 사유와 같은 값이라 화면이 같은 문구를 쓴다
 */
public class CouponNotApplicableException extends ConflictException {

    private final String reason;

    public CouponNotApplicableException(String reason) {
        super(message(reason));
        this.reason = reason;
    }

    private static String message(String reason) {
        return switch (reason) {
            case "DISCOUNT_MISMATCH" -> "쿠폰 할인액이 바뀌었습니다. 쿠폰을 다시 골라 주세요.";
            case "ALREADY_USED" -> "이미 다른 주문에 쓴 쿠폰입니다.";
            case "EXPIRED" -> "사용 기간이 지난 쿠폰입니다.";
            case "BELOW_MIN_ORDER_AMOUNT" -> "주문 금액이 쿠폰의 최소 주문 금액보다 적습니다.";
            default -> "쓸 수 없는 쿠폰입니다. 쿠폰을 다시 골라 주세요.";
        };
    }

    public String reason() {
        return reason;
    }

    @Override
    public Map<String, Object> properties() {
        return Map.of("couponRejection", reason);
    }
}
