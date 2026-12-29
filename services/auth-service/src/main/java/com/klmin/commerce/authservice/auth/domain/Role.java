package com.klmin.commerce.authservice.auth.domain;

/** 권한은 역할만 쓴다 (ADR 0008). access token 의 {@code roles} 클레임에 이름 그대로 들어간다 */
public enum Role {
    USER,
    /** 관리자 화면과 {@code /api/admin/**} */
    ADMIN,
    /** 다른 회원에게 ADMIN 을 주고 뺄 수 있는 사람 (ADR 0066). 관리자 API 는 ADMIN 으로 열리므로 늘 ADMIN 과 함께 준다 */
    SUPER_ADMIN
}
