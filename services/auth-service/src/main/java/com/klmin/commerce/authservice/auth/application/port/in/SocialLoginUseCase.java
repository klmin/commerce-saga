package com.klmin.commerce.authservice.auth.application.port.in;

import com.klmin.commerce.authservice.auth.domain.EmailAddress;
import com.klmin.commerce.authservice.auth.domain.SocialIdentity;
import com.klmin.commerce.authservice.auth.domain.VerifiedEmail;

import java.util.Optional;

/**
 * 소셜 로그인과 첫 로그인의 가입 마무리 (ADR 0044 4절). 회원이 정해지기 전까지의 상태(어느 소셜 계정, 인증한 이메일)는
 * 호출하는 쪽이 SSO 세션에 들고 있다가 넘긴다
 */
public interface SocialLoginUseCase {

    /**
     * 이 소셜 계정이 붙은 회원. 없으면 비어 있다(가입 마무리로)
     *
     * @throws com.klmin.commerce.authservice.auth.application.InvalidCredentialsException 정지된 회원
     */
    Optional<AuthenticatedUserResult> findMember(SocialIdentity identity);

    /** 가입 마무리의 코드를 보낸다. 가입된 이메일이어도 답은 같다 */
    void sendCode(SendEmailCodeCommand command);

    /** 코드를 확인하고 쓴다(한 번만) */
    VerifiedEmail verifyEmail(String email, String code);

    /** 이미 회원이 있는 이메일인가. 코드를 맞힌 사람(= 그 메일함 주인)에게만 알린다 */
    boolean isRegistered(EmailAddress email);

    /**
     * 새 회원으로 가입한다
     *
     * @throws com.klmin.commerce.authservice.auth.application.DuplicateEmailException 이미 회원이 있는 이메일. 연결만 할 수 있다
     */
    AuthenticatedUserResult signUp(SocialSignUpCommand command);

    /** 인증한 이메일의 기존 회원에 소셜 계정을 붙인다 */
    AuthenticatedUserResult link(SocialIdentity identity, VerifiedEmail email);
}
