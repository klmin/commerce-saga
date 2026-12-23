package com.klmin.commerce.authservice.auth.application.service;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

/**
 * 이메일 코드 인증 (ADR 0044 3절). application.yml 의 {@code auth.email-verification}
 *
 * @param enabled           끄면 이메일 없이 가입한다(메일 발송이 준비되지 않은 환경)
 * @param codeTtl           코드 수명
 * @param maxTries          코드 하나를 틀릴 수 있는 횟수
 * @param resendInterval    같은 이메일로 다시 보내기까지
 * @param sendWindow        아래 두 횟수를 세는 창
 * @param maxSendsPerEmail  한 이메일이 받는 횟수. 남의 메일함을 채우지 못하게
 * @param maxSendsPerClient 한 클라이언트(IP)가 보내는 횟수. 여러 주소로 퍼뜨리지 못하게
 */
@ConfigurationProperties("auth.email-verification")
public record EmailVerificationPolicy(boolean enabled, Duration codeTtl, int maxTries, Duration resendInterval,
                                      Duration sendWindow, int maxSendsPerEmail, int maxSendsPerClient) {
}
