package com.klmin.commerce.authservice.auth.application;

import com.klmin.commerce.authservice.common.error.TooManyRequestsException;

import java.time.Duration;

public class EmailCodeThrottledException extends TooManyRequestsException {

    public EmailCodeThrottledException(Duration retryAfter) {
        super("인증 메일을 너무 자주 요청했습니다. 잠시 후 다시 시도해 주세요.", retryAfter);
    }
}
