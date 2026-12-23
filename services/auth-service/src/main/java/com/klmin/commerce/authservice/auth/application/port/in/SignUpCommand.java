package com.klmin.commerce.authservice.auth.application.port.in;

/** @param email·emailCode 이메일 인증을 쓸 때만 본다 (ADR 0044) */
public record SignUpCommand(String loginId, String password, String email, String emailCode) {

    @Override
    public String toString() {
        return "SignUpCommand[loginId=" + loginId + ", password=***, email=***, emailCode=***]";
    }
}
