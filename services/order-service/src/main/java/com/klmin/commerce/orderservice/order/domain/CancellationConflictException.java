package com.klmin.commerce.orderservice.order.domain;

import com.klmin.commerce.orderservice.common.error.ConflictException;

import java.util.Map;

/**
 * 지금 주문 상태로는 취소·반품을 받을 수 없음 (409, ADR 0024). 요청 형식은 맞으므로 400 이 아니다.
 * {@code code} 로 화면이 이유를 나눠 보인다.
 */
public class CancellationConflictException extends ConflictException {

    public enum Code {
        /** 완료되지 않은 주문 (진행 중이면 전체 취소 API) 또는 이미 취소된 주문 */
        NOT_COMPLETED("완료된 주문만 상품을 골라 취소할 수 있습니다."),
        /** 완료 후 취소·반품 기한이 지남 */
        RETURN_WINDOW_EXPIRED("취소·반품 기한이 지났습니다."),
        /** 이미 취소된 줄이 들어 있음 */
        ALREADY_CANCELLED("이미 취소된 상품이 있습니다."),
        /** 이 주문에 진행 중인 취소 건이 있음 (끝난 뒤 다시) */
        CANCELLATION_IN_PROGRESS("진행 중인 취소가 끝난 뒤 다시 요청해 주세요.");

        private final String message;

        Code(String message) {
            this.message = message;
        }
    }

    private final Code code;

    public CancellationConflictException(Code code) {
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
