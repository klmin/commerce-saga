package com.klmin.commerce.authservice.auth.adapter.in.oauth;

import com.klmin.commerce.authservice.auth.adapter.in.web.SsoLogin;
import com.klmin.commerce.authservice.auth.application.EmailNotVerifiedException;
import com.klmin.commerce.authservice.auth.application.InvalidEmailCodeException;
import com.klmin.commerce.authservice.auth.application.PendingSocialLoginNotFoundException;
import com.klmin.commerce.authservice.auth.application.port.in.AuthenticatedUserResult;
import com.klmin.commerce.authservice.auth.application.port.in.SendEmailCodeCommand;
import com.klmin.commerce.authservice.auth.application.port.in.SocialLoginUseCase;
import com.klmin.commerce.authservice.auth.application.port.in.SocialSignUpCommand;
import com.klmin.commerce.authservice.auth.domain.EmailAddress;
import com.klmin.commerce.authservice.auth.domain.VerifiedEmail;
import com.klmin.commerce.authservice.common.web.ClientIpResolver;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.net.URI;
import java.time.Clock;

/**
 * 소셜 첫 로그인의 "가입 마무리" 화면 (ADR 0044 4절). fetch 로 부른다(CSRF 헤더). 순서는 이메일 코드 확인 → 새로 가입하거나 기존 계정에 연결.
 * 어느 소셜 계정인지와 인증한 이메일은 요청이 아니라 세션({@link PendingSocialLogin})에서만 읽는다
 */
@RestController
@RequestMapping("/social/signup")
class SocialSignUpController {

    private static final URI INVALID_CODE = URI.create("urn:commerce-saga:problem:invalid-email-code");

    private final SocialLoginUseCase socialLogin;
    private final SsoLogin ssoLogin;
    private final ClientIpResolver clientIps;
    private final Clock clock;

    SocialSignUpController(SocialLoginUseCase socialLogin, SsoLogin ssoLogin, ClientIpResolver clientIps, Clock clock) {
        this.socialLogin = socialLogin;
        this.ssoLogin = ssoLogin;
        this.clientIps = clientIps;
        this.clock = clock;
    }

    /** 지금 어느 단계인지. 화면을 새로고침해도 이어진다. 소셜 로그인 결과가 없거나 오래됐으면 404 */
    @GetMapping
    ResponseEntity<PendingResponse> pending(HttpServletRequest request) {
        return noStore(responseOf(find(request)));
    }

    /** 가입된 이메일이어도 응답이 같다 */
    @PostMapping("/codes")
    @ResponseStatus(HttpStatus.ACCEPTED)
    void sendCode(@RequestBody SendCodeRequest body, HttpServletRequest request) {
        PendingSocialLogin pending = find(request);
        socialLogin.sendCode(new SendEmailCodeCommand(body.email(), clientIps.resolve(request)));
        pending.codeSent(new EmailAddress(body.email()), clock.instant()).save(request.getSession());
    }

    /** 코드를 확인한다. 이미 가입된 이메일인지는 이 응답(= 그 메일함 주인)부터 알린다 */
    @PostMapping("/email")
    ResponseEntity<PendingResponse> verifyEmail(@RequestBody VerifyEmailRequest body, HttpServletRequest request) {
        PendingSocialLogin verified = find(request).verified(socialLogin.verifyEmail(body.email(), body.emailCode()));
        verified.save(request.getSession());
        return noStore(responseOf(verified));
    }

    @PostMapping
    ResponseEntity<SignedInResponse> signUp(@RequestBody SignUpRequest body, HttpServletRequest request,
                                            HttpServletResponse response) {
        PendingSocialLogin pending = find(request);
        return signIn(socialLogin.signUp(new SocialSignUpCommand(pending.identity(), verifiedEmail(pending), body.nickname())),
                request, response);
    }

    /** 인증한 이메일의 기존 계정에 연결 */
    @PostMapping("/link")
    ResponseEntity<SignedInResponse> link(HttpServletRequest request, HttpServletResponse response) {
        PendingSocialLogin pending = find(request);
        return signIn(socialLogin.link(pending.identity(), verifiedEmail(pending)), request, response);
    }

    private ResponseEntity<SignedInResponse> signIn(AuthenticatedUserResult user, HttpServletRequest request,
                                                    HttpServletResponse response) {
        PendingSocialLogin.clear(request.getSession());
        return noStore(new SignedInResponse(
                ssoLogin.signIn(SocialLoginSuccessHandler.authenticated(user), request, response)));
    }

    private PendingSocialLogin find(HttpServletRequest request) {
        return PendingSocialLogin.find(request.getSession(false), clock.instant())
                .orElseThrow(PendingSocialLoginNotFoundException::new);
    }

    private static VerifiedEmail verifiedEmail(PendingSocialLogin pending) {
        return pending.verifiedEmail().orElseThrow(EmailNotVerifiedException::new);
    }

    private PendingResponse responseOf(PendingSocialLogin pending) {
        return new PendingResponse(pending.provider(), pending.email(), pending.verifiedAt() != null,
                pending.verifiedEmail().map(VerifiedEmail::address).filter(socialLogin::isRegistered).isPresent(),
                pending.nickname());
    }

    private static <T> ResponseEntity<T> noStore(T body) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(body);
    }

    @ExceptionHandler(InvalidEmailCodeException.class)
    ProblemDetail invalidCode(InvalidEmailCodeException e) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, e.getMessage());
        problem.setType(INVALID_CODE);
        return problem;
    }

    /** @param registered 인증한 이메일의 계정이 이미 있다(연결만 할 수 있다). 인증 전에는 늘 false */
    record PendingResponse(String provider, String email, boolean verified, boolean registered, String nickname) {
    }

    /** @param redirectTo 이어서 갈 주소 (앱에서 시작한 로그인이면 저장된 인가 요청) */
    record SignedInResponse(String redirectTo) {
    }

    record SendCodeRequest(String email) {
    }

    record VerifyEmailRequest(String email, String emailCode) {

        @Override
        public String toString() {
            return "VerifyEmailRequest[***]";
        }
    }

    record SignUpRequest(String nickname) {
    }
}
