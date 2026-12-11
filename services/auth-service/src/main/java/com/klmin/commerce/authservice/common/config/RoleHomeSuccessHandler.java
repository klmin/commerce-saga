package com.klmin.commerce.authservice.common.config;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.web.authentication.SavedRequestAwareAuthenticationSuccessHandler;

/**
 * 폼 로그인 성공 뒤 갈 곳. 저장해 둔 인가 요청이 있으면 그리로(인가 흐름이 이어진다: app·admin 에서 시작한 로그인은 모두 이쪽).
 * 없으면(인증 화면에 바로 들어와 로그인) 역할로 고른다: ADMIN 이면 관리자 화면, 아니면 사용자 화면.
 * 관리자도 사용자 화면은 주소만 열면 SSO 세션으로 바로 들어간다
 */
class RoleHomeSuccessHandler extends SavedRequestAwareAuthenticationSuccessHandler {

    static final String ADMIN_ROLE = "ROLE_ADMIN";

    private final String webHome;
    private final String adminHome;

    RoleHomeSuccessHandler(String webHome, String adminHome) {
        this.webHome = webHome;
        this.adminHome = adminHome;
        setDefaultTargetUrl(webHome);
    }

    @Override
    protected String determineTargetUrl(HttpServletRequest request, HttpServletResponse response,
                                        Authentication authentication) {
        return isAdmin(authentication) ? adminHome : webHome;
    }

    private static boolean isAdmin(Authentication authentication) {
        return authentication != null && authentication.getAuthorities().stream()
                .map(GrantedAuthority::getAuthority)
                .anyMatch(ADMIN_ROLE::equals);
    }
}
