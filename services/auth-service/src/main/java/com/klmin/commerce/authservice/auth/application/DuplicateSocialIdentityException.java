package com.klmin.commerce.authservice.auth.application;

import com.klmin.commerce.authservice.common.error.ConflictException;

public class DuplicateSocialIdentityException extends ConflictException {

    public DuplicateSocialIdentityException() {
        super("이미 연결된 소셜 계정입니다. 소셜 로그인을 다시 해 주세요.");
    }
}
