package com.klmin.commerce.authservice.common.error;

/** 외부 시스템이 잠시 안 됨 (503). 다시 하면 될 수 있다 */
public abstract class TemporarilyUnavailableException extends RuntimeException {

    protected TemporarilyUnavailableException(String message, Throwable cause) {
        super(message, cause);
    }
}
