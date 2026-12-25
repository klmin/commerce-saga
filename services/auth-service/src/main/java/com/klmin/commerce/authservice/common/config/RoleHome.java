package com.klmin.commerce.authservice.common.config;

import java.net.URI;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;

/**
 * 돌아갈 곳(저장해 둔 인가 요청)이 없을 때 로그인한 사용자를 보낼 화면: ADMIN 이면 관리자 화면, 아니면 사용자 화면.
 * 로그인 성공({@link RoleHomeSuccessHandler})과 이미 로그인한 브라우저가 인증 화면에 바로 온 경우(GET /login)가 같이 쓴다.
 * <p>사용자 화면의 홈은 로그인하지 않아도 보여 스스로 로그인을 시작하지 않는다. 그래서 홈이 아니라 Gateway 의 로그인 시작 주소로 보내
 * 방금 만든 SSO 세션으로 Gateway 세션까지 만든다(끝나면 Gateway 가 홈으로). 관리자 화면은 열면 스스로 로그인을 시작한다
 */
public record RoleHome(String web, String admin) {

    static final String ADMIN_ROLE = "ROLE_ADMIN";
    private static final String GATEWAY_LOGIN = "/oauth2/authorization/auto";

    static RoleHome ofHomes(String webHome, String adminHome) {
        return new RoleHome(URI.create(webHome).resolve(GATEWAY_LOGIN).toString(), adminHome);
    }

    public String of(Authentication authentication) {
        boolean isAdmin = authentication.getAuthorities().stream()
                .map(GrantedAuthority::getAuthority)
                .anyMatch(ADMIN_ROLE::equals);
        return isAdmin ? admin : web;
    }
}
