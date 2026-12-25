package com.klmin.commerce.productservice.common.error;

/** 지금 상태로는 할 수 없는 요청 (409). 기능별 예외가 상속한다 */
public abstract class ConflictException extends RuntimeException {

    protected ConflictException(String message) {
        super(message);
    }
}
