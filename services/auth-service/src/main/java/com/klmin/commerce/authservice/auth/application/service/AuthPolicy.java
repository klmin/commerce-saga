package com.klmin.commerce.authservice.auth.application.service;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

/**
 * 로그인 실패 제한 (ADR 0008 의 규칙을 ADR 0032 가 아이디 + 클라이언트 단위로 바꿈). application.yml 의 {@code auth.policy}.
 * 토큰 수명은 SAS 클라이언트 설정({@code auth.oauth})
 *
 * @param loginMaxFailures   한 클라이언트(IP)가 한 아이디로 이만큼 실패하면 그 클라이언트에서만 그 아이디를 잠근다
 * @param loginLock          실패 횟수를 세는 창이자 잠금 시간 (첫 실패부터)
 * @param accountMaxFailures 모든 클라이언트를 합쳐 한 아이디가 이만큼 실패하면 아이디 전체를 잠근다(여러 IP 로 나눈 대입).
 *                           남이 일부러 잠글 수 있는 문턱이라 클라이언트 단위보다 훨씬 높게 둔다
 */
@ConfigurationProperties("auth.policy")
public record AuthPolicy(int loginMaxFailures, Duration loginLock, int accountMaxFailures) {
}
