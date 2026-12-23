package com.klmin.commerce.authservice.auth.application;

import com.klmin.commerce.authservice.common.error.DomainValidationException;

/** 틀렸거나, 끝났거나, 너무 많이 틀린 코드. 셋을 구분해 알리지 않는다 */
public class InvalidEmailCodeException extends DomainValidationException {

    public InvalidEmailCodeException() {
        super("인증 코드가 맞지 않거나 만료되었습니다.");
    }
}
