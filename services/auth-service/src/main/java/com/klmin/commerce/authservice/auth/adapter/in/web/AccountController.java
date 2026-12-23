package com.klmin.commerce.authservice.auth.adapter.in.web;

import com.klmin.commerce.authservice.auth.adapter.in.oauth.UserPrincipal;
import com.klmin.commerce.authservice.auth.application.InvalidEmailCodeException;
import com.klmin.commerce.authservice.auth.application.port.in.AccountResult;
import com.klmin.commerce.authservice.auth.application.port.in.ManageAccountUseCase;
import com.klmin.commerce.authservice.auth.application.port.in.SendEmailCodeCommand;
import com.klmin.commerce.authservice.common.web.ClientIpResolver;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;
import java.time.Instant;
import java.util.List;

/**
 * 내 계정 API (ADR 0044 5절). 인증 화면 SPA({@code /my-account})가 SSO 세션 쿠키로 부른다. 대상은 늘 그 세션의 회원이다.
 * 바꾸는 요청은 CSRF 헤더가 필요하고 로그인하지 않았으면 401(로그인 체인 설정). 소셜 연결·해제는 {@code SocialLinkController}
 */
@RestController
@RequestMapping("/account")
class AccountController {

    private final ManageAccountUseCase accounts;
    private final ClientIpResolver clientIps;

    AccountController(ManageAccountUseCase accounts, ClientIpResolver clientIps) {
        this.accounts = accounts;
        this.clientIps = clientIps;
    }

    /** 화면(사용자 화면의 "내 계정" 링크)이 여는 주소. {@link DevicesController} 의 {@code /sessions/login} 과 같은 방식이다 */
    @GetMapping("/login")
    void open(HttpServletRequest request, HttpServletResponse response) throws IOException {
        response.sendRedirect(request.getContextPath() + "/my-account");
    }

    @GetMapping("/profile")
    ResponseEntity<ProfileResponse> profile(Authentication authentication) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(ProfileResponse.of(accounts.account(UserPrincipal.require(authentication))));
    }

    @PutMapping("/nickname")
    NicknameBody changeNickname(@RequestBody NicknameBody body, Authentication authentication) {
        return new NicknameBody(accounts.changeNickname(UserPrincipal.require(authentication), body.nickname()));
    }

    /** 다른 회원의 이메일이어도 응답이 같다 */
    @PostMapping("/email/codes")
    @ResponseStatus(HttpStatus.ACCEPTED)
    void sendEmailCode(@RequestBody SendCodeRequest body, Authentication authentication, HttpServletRequest request) {
        accounts.sendEmailCode(UserPrincipal.require(authentication),
                new SendEmailCodeCommand(body.email(), clientIps.resolve(request)));
    }

    @PostMapping("/email")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void registerEmail(@RequestBody RegisterEmailRequest body, Authentication authentication) {
        accounts.registerEmail(UserPrincipal.require(authentication), body.email(), body.emailCode());
    }

    @ExceptionHandler(InvalidEmailCodeException.class)
    ProblemDetail invalidCode(InvalidEmailCodeException e) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, e.getMessage());
        problem.setType(PasswordResetController.INVALID_CODE);
        return problem;
    }

    record ProfileResponse(String nickname, String loginId, String email, List<Identity> identities) {

        record Identity(String provider, Instant linkedAt) {
        }

        static ProfileResponse of(AccountResult account) {
            return new ProfileResponse(account.nickname(), account.loginId(), account.email(),
                    account.identities().entrySet().stream()
                            .map(linked -> new Identity(linked.getKey().id(), linked.getValue())).toList());
        }
    }

    record NicknameBody(String nickname) {
    }

    record SendCodeRequest(String email) {
    }

    record RegisterEmailRequest(String email, String emailCode) {

        @Override
        public String toString() {
            return "RegisterEmailRequest[***]";
        }
    }
}
