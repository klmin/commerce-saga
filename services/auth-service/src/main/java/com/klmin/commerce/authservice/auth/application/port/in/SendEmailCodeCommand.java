package com.klmin.commerce.authservice.auth.application.port.in;

public record SendEmailCodeCommand(String email, String clientIp) {
}
