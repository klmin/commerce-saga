package com.klmin.commerce.authservice.auth.adapter.in.web;

import com.klmin.commerce.authservice.auth.adapter.in.oauth.PasswordAuthenticationProvider;
import com.klmin.commerce.authservice.auth.application.DuplicateEmailException;
import com.klmin.commerce.authservice.auth.application.DuplicateLoginIdException;
import com.klmin.commerce.authservice.auth.application.InvalidEmailCodeException;
import com.klmin.commerce.authservice.auth.application.port.in.SignUpCommand;
import com.klmin.commerce.authservice.auth.application.port.in.SignUpUseCase;
import com.klmin.commerce.authservice.auth.application.port.in.TokenClaimsUseCase;
import com.klmin.commerce.authservice.common.error.DomainValidationException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;

import java.io.IOException;
import java.util.UUID;

/**
 * 인증 화면의 가입 폼 {@code POST /signup} (설계 문서 4절 "가입", ADR 0017).
 * 회원 저장 + {@code UserRegistered} outbox 는 지금 가입과 같은 한 트랜잭션이다({@link SignUpUseCase}).
 * 가입하면 바로 로그인(SSO 세션)하고, 저장된 인가 요청이 있으면 그리로(인가 흐름을 이어 화면으로), 없으면 사용자 화면으로 간다.
 * 실패는 {@code register?error=…} 로 돌아간다(상대 경로라 경로 방식에서도 맞다).
 */
@Controller
class SignUpFormController {

    private final SignUpUseCase signUp;
    private final TokenClaimsUseCase claims;
    private final SsoLogin ssoLogin;

    SignUpFormController(SignUpUseCase signUp, TokenClaimsUseCase claims, SsoLogin ssoLogin) {
        this.signUp = signUp;
        this.claims = claims;
        this.ssoLogin = ssoLogin;
    }

    @PostMapping("/signup")
    void signUp(@RequestParam(defaultValue = "") String loginId, @RequestParam(defaultValue = "") String password,
                @RequestParam(defaultValue = "") String email, @RequestParam(defaultValue = "") String emailCode,
                HttpServletRequest request, HttpServletResponse response) throws IOException {
        UUID userId;
        try {
            userId = signUp.signUp(new SignUpCommand(loginId, password, email, emailCode));
        } catch (DuplicateLoginIdException e) {
            response.sendRedirect("register?error=duplicate");
            return;
        } catch (DuplicateEmailException e) {
            response.sendRedirect("register?error=email");
            return;
        } catch (InvalidEmailCodeException e) {
            response.sendRedirect("register?error=code");
            return;
        } catch (DomainValidationException e) {
            response.sendRedirect("register?error=invalid");
            return;
        }
        response.sendRedirect(ssoLogin.signIn(
                PasswordAuthenticationProvider.authenticated(claims.currentClaims(userId)), request, response));
    }
}
