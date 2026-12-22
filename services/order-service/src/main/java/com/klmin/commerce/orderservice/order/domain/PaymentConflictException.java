package com.klmin.commerce.orderservice.order.domain;

import com.klmin.commerce.orderservice.common.error.ConflictException;

import java.util.Map;

/**
 * 지금 주문 상태로는 결제 인증을 받을 수 없음 (409, ADR 0043). {@code code} 로 화면이 이유를 나눠 보인다.
 */
public class PaymentConflictException extends ConflictException {

    public enum Code {
        /** 결제를 기다리는 단계가 아님 (아직 앞 단계, 기다리다 시간이 지나 취소됨, 사용자가 취소함) */
        NOT_AWAITING_PAYMENT("지금은 결제할 수 없는 주문입니다."),
        /** 이미 다른 결제를 받음 */
        PAYMENT_KEY_MISMATCH("이미 다른 결제가 진행 중입니다."),
        /** 결제 금액이 주문의 결제 금액과 다름 */
        AMOUNT_MISMATCH("결제 금액이 주문 금액과 다릅니다.");

        private final String message;

        Code(String message) {
            this.message = message;
        }
    }

    private final Code code;

    public PaymentConflictException(Code code) {
        super(code.message);
        this.code = code;
    }

    public Code code() {
        return code;
    }

    @Override
    public Map<String, Object> properties() {
        return Map.of("code", code.name());
    }
}
