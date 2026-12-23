package com.klmin.commerce.authservice.auth.adapter.in.web;

import com.klmin.commerce.authservice.auth.application.port.in.SendEmailCodeCommand;
import com.klmin.commerce.authservice.auth.application.port.in.SendEmailCodeUseCase;
import com.klmin.commerce.authservice.common.web.ClientIpResolver;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * 가입 화면의 "코드 받기" {@code POST /account/email-codes} (ADR 0044 3절). 화면이 fetch 로 부른다(CSRF 헤더).
 * 이미 가입된 이메일이어도 응답이 같다
 */
@RestController
class EmailCodeController {

    private final SendEmailCodeUseCase emailCodes;
    private final ClientIpResolver clientIps;

    EmailCodeController(SendEmailCodeUseCase emailCodes, ClientIpResolver clientIps) {
        this.emailCodes = emailCodes;
        this.clientIps = clientIps;
    }

    @PostMapping("/account/email-codes")
    @ResponseStatus(HttpStatus.ACCEPTED)
    void send(@RequestBody SendEmailCodeRequest body, HttpServletRequest request) {
        emailCodes.sendSignUpCode(new SendEmailCodeCommand(body.email(), clientIps.resolve(request)));
    }

    record SendEmailCodeRequest(String email) {
    }
}
