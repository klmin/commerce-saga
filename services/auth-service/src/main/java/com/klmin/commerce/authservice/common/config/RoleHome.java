package com.klmin.commerce.authservice.common.config;

import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;

/**
 * 돌아갈 곳(저장해 둔 인가 요청)이 없을 때 로그인한 사용자를 보낼 화면: ADMIN 이면 관리자 화면, 아니면 사용자 화면.
 * 로그인 성공({@link RoleHomeSuccessHandler})과 이미 로그인한 브라우저가 인증 화면에 바로 온 경우(GET /login)가 같이 쓴다.
 * 관리자도 사용자 화면은 주소만 열면 SSO 세션으로 바로 들어간다
 */
public record RoleHome(String web, String admin) {

    static final String ADMIN_ROLE = "ROLE_ADMIN";

    public String of(Authentication authentication) {
        boolean isAdmin = authentication.getAuthorities().stream()
                .map(GrantedAuthority::getAuthority)
                .anyMatch(ADMIN_ROLE::equals);
        return isAdmin ? admin : web;
    }
}
