package com.klmin.commerce.authservice.auth.application;

import com.klmin.commerce.authservice.common.error.ConflictException;

/** 이 회원은 인증한 이메일이 이미 있다. 남의 이메일과 겹치는 것은 {@link DuplicateEmailException} */
public class EmailAlreadyRegisteredException extends ConflictException {

    public EmailAlreadyRegisteredException() {
        super("이미 이메일을 등록한 계정입니다.");
    }
}
