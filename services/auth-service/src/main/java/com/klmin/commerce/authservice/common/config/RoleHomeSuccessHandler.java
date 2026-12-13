package com.klmin.commerce.authservice.common.config;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.core.Authentication;
import org.springframework.security.web.authentication.SavedRequestAwareAuthenticationSuccessHandler;

/**
 * 폼 로그인 성공 뒤 갈 곳. 저장해 둔 인가 요청이 있으면 그리로(인가 흐름이 이어진다: app·admin 에서 시작한 로그인은 모두 이쪽).
 * 없으면(인증 화면에 바로 들어와 로그인) 역할로 고른 화면({@link RoleHome})
 */
class RoleHomeSuccessHandler extends SavedRequestAwareAuthenticationSuccessHandler {

    private final RoleHome roleHome;

    RoleHomeSuccessHandler(RoleHome roleHome) {
        this.roleHome = roleHome;
        setDefaultTargetUrl(roleHome.web());
    }

    @Override
    protected String determineTargetUrl(HttpServletRequest request, HttpServletResponse response,
                                        Authentication authentication) {
        return roleHome.of(authentication);
    }
}
