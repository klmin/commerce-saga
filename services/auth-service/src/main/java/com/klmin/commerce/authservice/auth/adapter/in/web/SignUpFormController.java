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
import java.io.IOException;
import java.net.URI;
import java.util.UUID;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;

/**
 * 가입 {@code POST /signup} (설계 문서 4절 "가입", ADR 0017). 인증 화면은 JSON(fetch)으로 보내 거절돼도 입력이 남고,
 * 스크립트와 배포 중의 옛 화면은 폼으로 보낸다.
 * 회원 저장 + {@code UserRegistered} outbox 는 지금 가입과 같은 한 트랜잭션이다({@link SignUpUseCase}).
 * 가입하면 바로 로그인(SSO 세션)하고, 저장된 인가 요청이 있으면 그리로(인가 흐름을 이어 화면으로), 없으면 사용자 화면으로 간다.
 * 폼의 실패는 {@code register?error=…} 로 돌아가고(상대 경로라 경로 방식에서도 맞다), JSON 의 실패는 {@code type} 으로 이유를 구분한다.
 */
@Controller
class SignUpFormController {

    static final URI DUPLICATE_LOGIN_ID = URI.create("urn:commerce-saga:problem:duplicate-login-id");
    static final URI DUPLICATE_EMAIL = URI.create("urn:commerce-saga:problem:duplicate-email");

    private final SignUpUseCase signUp;
    private final TokenClaimsUseCase claims;
    private final SsoLogin ssoLogin;

    SignUpFormController(SignUpUseCase signUp, TokenClaimsUseCase claims, SsoLogin ssoLogin) {
        this.signUp = signUp;
        this.claims = claims;
        this.ssoLogin = ssoLogin;
    }

    @PostMapping("/signup")
    void signUp(
            @RequestParam(defaultValue = "") String loginId,
            @RequestParam(defaultValue = "") String password,
            @RequestParam(defaultValue = "") String email,
            @RequestParam(defaultValue = "") String emailCode,
            HttpServletRequest request,
            HttpServletResponse response)
            throws IOException {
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
        response.sendRedirect(signIn(userId, request, response));
    }

    @PostMapping(path = "/signup", consumes = MediaType.APPLICATION_JSON_VALUE)
    ResponseEntity<SignedInResponse> signUp(
            @RequestBody SignUpRequest body, HttpServletRequest request, HttpServletResponse response) {
        UUID userId = signUp.signUp(new SignUpCommand(body.loginId(), body.password(), body.email(), body.emailCode()));
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(new SignedInResponse(signIn(userId, request, response)));
    }

    private String signIn(UUID userId, HttpServletRequest request, HttpServletResponse response) {
        return ssoLogin.signIn(
                PasswordAuthenticationProvider.authenticated(claims.currentClaims(userId)), request, response);
    }

    @ExceptionHandler(DuplicateLoginIdException.class)
    ProblemDetail duplicateLoginId(DuplicateLoginIdException e) {
        return problem(HttpStatus.CONFLICT, DUPLICATE_LOGIN_ID, e);
    }

    @ExceptionHandler(DuplicateEmailException.class)
    ProblemDetail duplicateEmail(DuplicateEmailException e) {
        return problem(HttpStatus.CONFLICT, DUPLICATE_EMAIL, e);
    }

    @ExceptionHandler(InvalidEmailCodeException.class)
    ProblemDetail invalidCode(InvalidEmailCodeException e) {
        return problem(HttpStatus.BAD_REQUEST, PasswordResetController.INVALID_CODE, e);
    }

    private static ProblemDetail problem(HttpStatus status, URI type, RuntimeException e) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, e.getMessage());
        problem.setType(type);
        return problem;
    }

    /** 비밀번호·코드가 로그에 남지 않게 toString 을 가린다 */
    record SignUpRequest(String loginId, String password, String email, String emailCode) {

        @Override
        public String toString() {
            return "SignUpRequest[***]";
        }
    }

    /** @param redirectTo 이어서 갈 주소 (앱에서 시작한 로그인이면 저장된 인가 요청) */
    record SignedInResponse(String redirectTo) {}
}
