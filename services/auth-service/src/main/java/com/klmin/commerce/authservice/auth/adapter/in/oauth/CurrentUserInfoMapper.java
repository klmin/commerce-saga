package com.klmin.commerce.authservice.auth.adapter.in.oauth;

import com.klmin.commerce.authservice.auth.application.InvalidCredentialsException;
import com.klmin.commerce.authservice.auth.application.port.in.AuthenticatedUserResult;
import com.klmin.commerce.authservice.auth.application.port.in.TokenClaimsUseCase;
import java.util.function.Function;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.core.OAuth2ErrorCodes;
import org.springframework.security.oauth2.core.oidc.OidcUserInfo;
import org.springframework.security.oauth2.server.authorization.oidc.authentication.OidcUserInfoAuthenticationContext;
import org.springframework.stereotype.Component;

/**
 * {@code /userinfo} 의 답 (ADR 0044). SAS 기본값은 ID token 을 만들 때의 클레임이라, 바꾼 닉네임이 바로 보이게 DB 의 지금 값을 준다.
 * 항목은 ID token 의 화면용 클레임({@link UserClaimsTokenCustomizer})과 같다. 정지·삭제된 회원은 401
 */
@Component
class CurrentUserInfoMapper implements Function<OidcUserInfoAuthenticationContext, OidcUserInfo> {

    private final TokenClaimsUseCase useCase;

    CurrentUserInfoMapper(TokenClaimsUseCase useCase) {
        this.useCase = useCase;
    }

    @Override
    public OidcUserInfo apply(OidcUserInfoAuthenticationContext context) {
        String subject = context.getAuthorization().getPrincipalName();
        try {
            AuthenticatedUserResult user =
                    useCase.currentClaims(UserPrincipal.userId(subject).orElseThrow(InvalidCredentialsException::new));
            OidcUserInfo.Builder info = OidcUserInfo.builder().subject(subject).nickname(user.nickname());
            if (user.loginId() != null) {
                info.preferredUsername(user.loginId());
            }
            return info.build();
        } catch (InvalidCredentialsException e) {
            throw new OAuth2AuthenticationException(OAuth2ErrorCodes.INVALID_TOKEN);
        }
    }
}
