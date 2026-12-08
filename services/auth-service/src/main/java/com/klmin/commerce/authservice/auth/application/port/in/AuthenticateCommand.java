package com.klmin.commerce.authservice.auth.application.port.in;

/**
 * 로그인 폼의 자격 확인
 *
 * @param clientIp 실패를 아이디 + 클라이언트별로 센다(ADR 0032). 모르면 {@code "unknown"}
 */
public record AuthenticateCommand(String loginId, String password, String clientIp) {

    @Override
    public String toString() {
        return "AuthenticateCommand[loginId=" + loginId + ", password=***, clientIp=" + clientIp + "]";
    }
}
