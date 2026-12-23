package com.klmin.commerce.authservice.auth.application;

import com.klmin.commerce.authservice.common.error.ConflictException;

/** 이미 가입된 이메일. 코드를 확인한 뒤(= 그 메일함 주인)에만 알린다 */
public class DuplicateEmailException extends ConflictException {

    public DuplicateEmailException() {
        super("이미 가입된 이메일입니다.");
    }
}
