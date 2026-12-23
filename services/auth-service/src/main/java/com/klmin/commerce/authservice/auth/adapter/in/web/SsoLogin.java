package com.klmin.commerce.authservice.auth.adapter.in.web;

import com.klmin.commerce.authservice.auth.adapter.in.oauth.UserPrincipal;
import com.klmin.commerce.authservice.common.config.RoleHome;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.context.SecurityContextHolderStrategy;
import org.springframework.security.web.authentication.session.ChangeSessionIdAuthenticationStrategy;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.security.web.savedrequest.DefaultSavedRequest;
import org.springframework.security.web.savedrequest.HttpSessionRequestCache;
import org.springframework.security.web.savedrequest.RequestCache;
import org.springframework.security.web.savedrequest.SavedRequest;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** 로그인 폼을 거치지 않고(가입 직후, 소셜 로그인) SSO 세션에 로그인시킨다. 로그인 폼과 같은 순서로 한다 */
@Component
public class SsoLogin {

    /** 로그인하려던 곳: SAS 인가 요청(앱에서 시작한 로그인), 기기·내 계정 화면을 여는 주소 */
    private static final List<String> RESUMABLE = List.of("/oauth2/authorize", "/sessions/login", "/account/login");

    private final DeviceLoginRecorder deviceRecorder;
    private final RoleHome roleHome;
    private final SecurityContextHolderStrategy contexts = SecurityContextHolder.getContextHolderStrategy();
    private final SecurityContextRepository contextRepository = new HttpSessionSecurityContextRepository();
    private final RequestCache requestCache = new HttpSessionRequestCache();
    private final ChangeSessionIdAuthenticationStrategy sessionFixation = new ChangeSessionIdAuthenticationStrategy();

    SsoLogin(DeviceLoginRecorder deviceRecorder, RoleHome roleHome) {
        this.deviceRecorder = deviceRecorder;
        this.roleHome = roleHome;
    }

    /** @return 이어서 갈 주소. 저장된 요청이 있으면 그리로(인가 흐름이 이어진다), 없으면 역할로 고른 화면 */
    public String signIn(Authentication authentication, HttpServletRequest request, HttpServletResponse response) {
        // 세션 고정 공격을 막고(세션 id 교체) 바뀐 세션을 기기로 남긴다 (후속 5-6)
        sessionFixation.onAuthentication(authentication, request, response);
        deviceRecorder.onAuthentication(authentication, request, response);
        SecurityContext context = contexts.createEmptyContext();
        context.setAuthentication(authentication);
        contexts.setContext(context);
        contextRepository.saveContext(context, request, response);

        SavedRequest saved = requestCache.getRequest(request, response);
        requestCache.removeRequest(request, response);
        return resumable(saved, request).orElseGet(() -> roleHome.of(authentication));
    }

    /** 이 브라우저가 이미 로그인돼 있는지 (소셜 체인은 세션의 로그인 정보를 읽지 않는다) */
    public boolean isSignedIn(HttpServletRequest request) {
        return contextRepository.containsContext(request);
    }

    /** 이 브라우저에 로그인한 회원 */
    public Optional<UUID> signedInUser(HttpServletRequest request) {
        Authentication authentication = contextRepository.loadDeferredContext(request).get().getAuthentication();
        return authentication == null ? Optional.empty() : UserPrincipal.userId(authentication.getName());
    }

    /** 같은 출처의 경로만 쓰고 저장된 요청의 호스트는 쓰지 않는다(요청 헤더에서 온 값이라 다른 사이트로 보내지 않게) */
    private static Optional<String> resumable(SavedRequest saved, HttpServletRequest request) {
        if (!(saved instanceof DefaultSavedRequest original)
                || RESUMABLE.stream().noneMatch(path -> (request.getContextPath() + path).equals(original.getRequestURI()))) {
            return Optional.empty();
        }
        String query = original.getQueryString();
        return Optional.of(query == null ? original.getRequestURI() : original.getRequestURI() + "?" + query);
    }
}
