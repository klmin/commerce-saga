package com.klmin.commerce.authservice.auth.adapter.in.web;

import com.klmin.commerce.authservice.auth.application.port.in.SendEmailCodeUseCase;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 인증 화면(정적 SPA)이 로그인·가입 폼에 넣을 CSRF 토큰 (설계 문서 4절, ADR 0017).
 * 가입 화면이 이메일 칸을 보일지({@code emailVerification}, ADR 0044)도 함께 준다: 폼을 그리기 전에 늘 부르는 응답이라 요청을 더 만들지 않는다.
 * 토큰은 SSO 세션({@code AUTH_SESSION})에 있고 쿠키로 내보내지 않는다(Gateway 의 {@code XSRF-TOKEN} 쿠키와 겹치지 않게).
 */
@RestController
class CsrfController {

    private final SendEmailCodeUseCase emailCodes;

    CsrfController(SendEmailCodeUseCase emailCodes) {
        this.emailCodes = emailCodes;
    }

    @GetMapping("/csrf")
    ResponseEntity<CsrfResponse> csrf(CsrfToken token) {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(new CsrfResponse(token.getParameterName(), token.getHeaderName(), token.getToken(),
                        emailCodes.enabled()));
    }

    record CsrfResponse(String parameterName, String headerName, String token, boolean emailVerification) {
    }
}
