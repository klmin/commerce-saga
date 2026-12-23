package com.klmin.commerce.authservice.auth.application.port.in;

public record ResetPasswordCommand(String email, String emailCode, String newPassword, String clientIp) {

    @Override
    public String toString() {
        return "ResetPasswordCommand[email=***, emailCode=***, newPassword=***, clientIp=" + clientIp + "]";
    }
}
