package com.klmin.commerce.authservice.auth.domain;

/** 이메일 코드를 쓰는 곳. 다른 용도의 코드로는 확인되지 않는다 (ADR 0044 3절) */
public enum EmailCodePurpose {
    SIGNUP,
    PASSWORD_RESET
}
