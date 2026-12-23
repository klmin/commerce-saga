package com.klmin.commerce.authservice.auth.adapter.in.web;

import com.klmin.commerce.authservice.auth.application.InvalidEmailCodeException;
import com.klmin.commerce.authservice.auth.application.port.in.ResetPasswordCommand;
import com.klmin.commerce.authservice.auth.application.port.in.ResetPasswordUseCase;
import com.klmin.commerce.authservice.auth.application.port.in.SendEmailCodeCommand;
import com.klmin.commerce.authservice.common.web.ClientIpResolver;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.net.URI;

/** 비밀번호 재설정 화면 (ADR 0044 6절). 로그인하지 않고 fetch 로 부른다(CSRF 헤더) */
@RestController
@RequestMapping("/account/password-resets")
class PasswordResetController {

    /** 화면이 코드 칸 아래에 보일 오류를 다른 400 과 구분하는 type */
    static final URI INVALID_CODE = URI.create("urn:commerce-saga:problem:invalid-email-code");

    private final ResetPasswordUseCase passwords;
    private final ClientIpResolver clientIps;

    PasswordResetController(ResetPasswordUseCase passwords, ClientIpResolver clientIps) {
        this.passwords = passwords;
        this.clientIps = clientIps;
    }

    /** 가입되지 않은 이메일이어도 응답이 같다 */
    @PostMapping("/codes")
    @ResponseStatus(HttpStatus.ACCEPTED)
    void sendCode(@RequestBody SendCodeRequest body, HttpServletRequest request) {
        passwords.sendResetCode(new SendEmailCodeCommand(body.email(), clientIps.resolve(request)));
    }

    @PostMapping
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void reset(@RequestBody ResetRequest body, HttpServletRequest request) {
        passwords.reset(new ResetPasswordCommand(body.email(), body.emailCode(), body.newPassword(),
                clientIps.resolve(request)));
        // 로그인한 브라우저에서 바꿨으면 이 세션도 끝난 기기다. 요청 끝에 지워진 세션을 다시 저장하지 않게 여기서 끝낸다.
        // 로그인하지 않은 세션은 두어, 앱에서 시작한 로그인(저장된 인가 요청)이 새 비밀번호로 이어지게 한다
        if (DeviceSession.currentDeviceId(request) != null) {
            request.getSession().invalidate();
        }
    }

    @ExceptionHandler(InvalidEmailCodeException.class)
    ProblemDetail invalidCode(InvalidEmailCodeException e) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, e.getMessage());
        problem.setType(INVALID_CODE);
        return problem;
    }

    record SendCodeRequest(String email) {
    }

    /** 비밀번호·코드가 로그에 남지 않게 toString 을 가린다 */
    record ResetRequest(String email, String emailCode, String newPassword) {

        @Override
        public String toString() {
            return "ResetRequest[***]";
        }
    }
}
