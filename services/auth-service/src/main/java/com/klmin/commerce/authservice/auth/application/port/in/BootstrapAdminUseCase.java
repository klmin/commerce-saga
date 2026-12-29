package com.klmin.commerce.authservice.auth.application.port.in;

/** 새로 만든 환경의 첫 최고 관리자 (ADR 0066) */
public interface BootstrapAdminUseCase {

    /**
     * 최고 관리자가 한 명도 없을 때만 만든다. 이미 있는 회원은 바꾸지 않는다.
     *
     * @return 만들었으면 true, 최고 관리자가 이미 있으면 false
     * @throws com.klmin.commerce.authservice.auth.application.DuplicateLoginIdException 그 아이디를 다른 회원이 쓴다
     */
    boolean createIfAbsent(String loginId, String rawPassword);
}
