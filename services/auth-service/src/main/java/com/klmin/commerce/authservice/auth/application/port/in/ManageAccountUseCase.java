package com.klmin.commerce.authservice.auth.application.port.in;

import com.klmin.commerce.authservice.auth.domain.SocialIdentity;
import com.klmin.commerce.authservice.auth.domain.SocialProvider;

import java.util.UUID;

/**
 * 내 계정 (ADR 0044 5절). 대상은 늘 로그인한 회원({@code userId})이다.
 * 정지됐거나 없는 회원이면 모두 {@link com.klmin.commerce.authservice.auth.application.AccountNotFoundException}
 */
public interface ManageAccountUseCase {

    AccountResult account(UUID userId);

    /** @return 다듬은 닉네임 */
    String changeNickname(UUID userId, String nickname);

    /** 등록할 이메일로 코드를 보낸다. 다른 회원의 이메일이어도 답은 같다 */
    void sendEmailCode(UUID userId, SendEmailCodeCommand command);

    /**
     * 비어 있는 이메일을 등록한다
     *
     * @throws com.klmin.commerce.authservice.auth.application.EmailAlreadyRegisteredException 이미 등록했다
     * @throws com.klmin.commerce.authservice.auth.application.DuplicateEmailException         다른 회원의 이메일
     */
    void registerEmail(UUID userId, String email, String code);

    /**
     * 소셜 계정을 이 회원에 붙인다. 이미 이 회원 것이면 그대로 둔다
     *
     * @throws com.klmin.commerce.authservice.auth.application.DuplicateSocialIdentityException     다른 회원에 붙어 있다. 옮기지 않는다
     * @throws com.klmin.commerce.authservice.auth.application.SocialProviderAlreadyLinkedException 같은 회사의 다른 계정이 붙어 있다
     */
    void linkSocial(UUID userId, SocialIdentity identity);

    /** @throws com.klmin.commerce.authservice.auth.application.LastLoginMethodException 다른 로그인 수단이 없다 */
    void unlinkSocial(UUID userId, SocialProvider provider);
}
