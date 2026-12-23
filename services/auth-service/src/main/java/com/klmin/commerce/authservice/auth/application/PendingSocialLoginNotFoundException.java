package com.klmin.commerce.authservice.auth.application;

import com.klmin.commerce.authservice.common.error.NotFoundException;

/** 가입을 마무리할 소셜 로그인 결과가 이 세션에 없거나 오래됐다 */
public class PendingSocialLoginNotFoundException extends NotFoundException {

    public PendingSocialLoginNotFoundException() {
        super("소셜 로그인 정보가 없거나 오래되었습니다. 다시 로그인해 주세요.");
    }
}
