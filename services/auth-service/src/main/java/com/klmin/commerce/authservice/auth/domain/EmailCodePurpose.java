package com.klmin.commerce.authservice.auth.domain;

/** 이메일 코드를 쓰는 곳. 다른 용도의 코드로는 확인되지 않는다 (ADR 0044 3절) */
public enum EmailCodePurpose {
    SIGNUP,
    /** 소셜 첫 로그인의 가입 마무리·기존 계정 연결. 둘 중 무엇인지는 코드를 맞힌 뒤에 정해진다 */
    SOCIAL,
    PASSWORD_RESET,
    /** 내 계정 화면의 이메일 등록 */
    ACCOUNT
}
