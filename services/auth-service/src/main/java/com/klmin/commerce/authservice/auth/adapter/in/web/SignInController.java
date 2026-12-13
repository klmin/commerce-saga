package com.klmin.commerce.authservice.auth.adapter.in.web;

import com.klmin.commerce.authservice.common.config.RoleHome;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;

import java.io.IOException;

/**
 * 브라우저가 연 {@code GET /login}: 돌아갈 곳 없이 인증 화면에 바로 온 경우(인증 화면의 {@code /}·{@code /signin} 이 여기로 보낸다).
 * 로그인돼 있으면 로그인 창 대신 역할로 고른 화면으로, 아니면 로그인 화면으로. 로그인 폼 제출({@code POST /login})은 폼 로그인 필터가 받는다.
 * 요청을 저장하지 않아(로그인 체인에서 permitAll) 진행 중인 인가 요청을 덮지 않는다. 경로 방식이면 context path 에 /auth 가 붙어 있다
 */
@Controller
class SignInController {

    private final RoleHome roleHome;

    SignInController(RoleHome roleHome) {
        this.roleHome = roleHome;
    }

    /** 로그인 안 한 요청은 Authentication 이 null 이다(익명은 principal 로 보이지 않는다) */
    @GetMapping("/login")
    void open(Authentication authentication, HttpServletRequest request, HttpServletResponse response) throws IOException {
        boolean signedIn = authentication != null && authentication.isAuthenticated();
        response.sendRedirect(signedIn ? roleHome.of(authentication) : request.getContextPath() + "/signin");
    }
}
