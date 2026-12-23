package com.klmin.commerce.authservice.auth.application;

import com.klmin.commerce.authservice.common.error.ConflictException;

/** 해제하면 로그인할 방법이 없다 (ADR 0044 5절) */
public class LastLoginMethodException extends ConflictException {

    public LastLoginMethodException() {
        super("하나뿐인 로그인 수단은 해제할 수 없습니다.");
    }
}
