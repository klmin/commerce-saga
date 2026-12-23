package com.klmin.commerce.authservice.auth.application;

import com.klmin.commerce.authservice.common.error.ConflictException;

public class EmailNotVerifiedException extends ConflictException {

    public EmailNotVerifiedException() {
        super("이메일을 먼저 인증해 주세요.");
    }
}
