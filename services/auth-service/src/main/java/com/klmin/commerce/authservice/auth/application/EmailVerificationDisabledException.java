package com.klmin.commerce.authservice.auth.application;

import com.klmin.commerce.authservice.common.error.NotFoundException;

/** 이메일 인증을 끈 환경 (메일 발송 준비 전) */
public class EmailVerificationDisabledException extends NotFoundException {

    public EmailVerificationDisabledException() {
        super("이메일 인증을 사용하지 않습니다.");
    }
}
