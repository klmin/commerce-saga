package com.klmin.commerce.authservice.common.config;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.web.savedrequest.HttpSessionRequestCache;

class RoleHomeSuccessHandlerTest {

    static final String WEB = "https://app.example.com/";
    static final String ADMIN = "https://admin.example.com/";

    private final RoleHomeSuccessHandler handler = new RoleHomeSuccessHandler(RoleHome.ofHomes(WEB, ADMIN));

    @Test
    void 저장된_인가_요청이_없으면_ADMIN_은_관리자_화면으로() throws Exception {
        assertThat(redirect(new MockHttpServletRequest("POST", "/login"), user("ROLE_USER", "ROLE_ADMIN")))
                .isEqualTo(ADMIN);
    }

    @Test
    void 저장된_인가_요청이_없으면_일반_사용자는_사용자_화면의_로그인_시작으로() throws Exception {
        assertThat(redirect(new MockHttpServletRequest("POST", "/login"), user("ROLE_USER")))
                .isEqualTo("https://app.example.com/oauth2/authorization/auto");
    }

    @Test
    void 저장된_인가_요청이_있으면_역할과_상관없이_그리로() throws Exception {
        MockHttpServletRequest authorize = new MockHttpServletRequest("GET", "/oauth2/authorize");
        authorize.setQueryString("client_id=gateway-web");
        new HttpSessionRequestCache().saveRequest(authorize, new MockHttpServletResponse());

        MockHttpServletRequest login = new MockHttpServletRequest("POST", "/login");
        login.setSession(authorize.getSession());

        assertThat(redirect(login, user("ROLE_ADMIN"))).contains("/oauth2/authorize?client_id=gateway-web");
    }

    private String redirect(MockHttpServletRequest request, Authentication authentication) throws Exception {
        MockHttpServletResponse response = new MockHttpServletResponse();
        handler.onAuthenticationSuccess(request, response, authentication);
        return response.getRedirectedUrl();
    }

    private static Authentication user(String... roles) {
        return UsernamePasswordAuthenticationToken.authenticated(
                "01900000-0000-7000-8000-000000000001", null, AuthorityUtils.createAuthorityList(roles));
    }
}
