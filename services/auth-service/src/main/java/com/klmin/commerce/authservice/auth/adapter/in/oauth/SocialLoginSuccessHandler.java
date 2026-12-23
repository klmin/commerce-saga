package com.klmin.commerce.authservice.auth.adapter.in.oauth;

import com.klmin.commerce.authservice.auth.application.AccountNotFoundException;
import com.klmin.commerce.authservice.auth.adapter.in.web.SsoLogin;
import com.klmin.commerce.authservice.auth.application.DuplicateSocialIdentityException;
import com.klmin.commerce.authservice.auth.application.InvalidCredentialsException;
import com.klmin.commerce.authservice.auth.application.SocialProviderAlreadyLinkedException;
import com.klmin.commerce.authservice.auth.application.port.in.AuthenticatedUserResult;
import com.klmin.commerce.authservice.auth.application.port.in.ManageAccountUseCase;
import com.klmin.commerce.authservice.auth.application.port.in.SocialLoginUseCase;
import com.klmin.commerce.authservice.auth.domain.SocialIdentity;
import com.klmin.commerce.authservice.auth.domain.SocialProvider;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.core.authority.FactorGrantedAuthority;
import org.springframework.security.oauth2.client.authentication.OAuth2AuthenticationToken;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.core.oidc.StandardClaimNames;
import org.springframework.security.web.authentication.AuthenticationSuccessHandler;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.time.Clock;
import java.util.Optional;

/** 소셜 로그인이 끝났다: 붙어 있는 회원이 있으면 로그인, 없으면 결과를 세션에 두고 가입 마무리 화면으로 (ADR 0044 4절) */
@Component
class SocialLoginSuccessHandler implements AuthenticationSuccessHandler {

    private static final Logger log = LoggerFactory.getLogger(SocialLoginSuccessHandler.class);

    private final SocialLoginUseCase socialLogin;
    private final ManageAccountUseCase accounts;
    private final SsoLogin ssoLogin;
    private final Clock clock;

    SocialLoginSuccessHandler(SocialLoginUseCase socialLogin, ManageAccountUseCase accounts, SsoLogin ssoLogin, Clock clock) {
        this.socialLogin = socialLogin;
        this.accounts = accounts;
        this.ssoLogin = ssoLogin;
        this.clock = clock;
    }

    @Override
    public void onAuthenticationSuccess(HttpServletRequest request, HttpServletResponse response,
                                        Authentication authentication) throws IOException {
        OAuth2AuthenticationToken token = (OAuth2AuthenticationToken) authentication;
        SocialIdentity identity = new SocialIdentity(
                SocialProvider.of(token.getAuthorizedClientRegistrationId()), token.getName());
        Optional<SocialLinkIntent> link = takeLinkIntent(request, identity.provider().id());
        if (link.isPresent()) {
            response.sendRedirect(request.getContextPath() + "/my-account?" + link(link.get(), identity));
            return;
        }
        Optional<AuthenticatedUserResult> member;
        try {
            member = socialLogin.findMember(identity);
        } catch (InvalidCredentialsException e) {
            response.sendRedirect(request.getContextPath() + "/signin?error=social");
            return;
        }
        if (member.isPresent()) {
            response.sendRedirect(ssoLogin.signIn(authenticated(member.get()), request, response));
            return;
        }
        if (ssoLogin.isSignedIn(request)) {
            // 가입은 로그아웃하고 한다. 로그인한 세션의 id 를 여기서 바꾸면 기기 기록과 어긋나 원격 로그아웃이 닿지 않는다
            response.sendRedirect(request.getContextPath() + "/login");
            return;
        }
        // 남이 심어 둔 세션에 내 소셜 결과를 넣지 않게 세션 id 를 바꾼다
        request.getSession();
        request.changeSessionId();
        PendingSocialLogin.start(identity, token.getPrincipal().getAttribute(StandardClaimNames.EMAIL), clock.instant())
                .save(request.getSession());
        response.sendRedirect(request.getContextPath() + "/social-signup");
    }

    /** 내 계정 화면에서 시작한 연결 (ADR 0044 5절). 세션과 로그인은 그대로다 @return 화면에 알릴 결과 */
    private String link(SocialLinkIntent intent, SocialIdentity identity) {
        try {
            accounts.linkSocial(intent.userId(), identity);
            return "linked=" + intent.provider();
        } catch (DuplicateSocialIdentityException e) {
            return "error=in-use";
        } catch (SocialProviderAlreadyLinkedException e) {
            return "error=already-linked";
        } catch (AccountNotFoundException e) {
            return "error=social";
        }
    }

    private Optional<SocialLinkIntent> takeLinkIntent(HttpServletRequest request, String provider) {
        return SocialLinkIntent.take(request.getSession(false), provider, ssoLogin.signedInUser(request), clock.instant());
    }

    /** 회사 화면에서 취소했거나 코드 확인에 실패했다 */
    void onFailure(HttpServletRequest request, HttpServletResponse response, AuthenticationException e) throws IOException {
        String code = e instanceof OAuth2AuthenticationException oauth ? oauth.getError().getErrorCode() : e.getClass().getSimpleName();
        // 코드는 돌아온 주소의 값일 수 있어 정해진 글자만 남긴다(로그 주입)
        log.warn("소셜 로그인 실패: {}", code.replaceAll("[^A-Za-z0-9_-]", "?"));
        String uri = request.getRequestURI();
        boolean linking = takeLinkIntent(request, uri.substring(uri.lastIndexOf('/') + 1)).isPresent();
        response.sendRedirect(request.getContextPath() + (linking ? "/my-account" : "/signin") + "?error=social");
    }

    static Authentication authenticated(AuthenticatedUserResult user) {
        return PasswordAuthenticationProvider.authenticated(user, FactorGrantedAuthority.AUTHORIZATION_CODE_AUTHORITY);
    }
}
