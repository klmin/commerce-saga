package com.klmin.commerce.authservice.auth.adapter.in.oauth;

import com.klmin.commerce.authservice.auth.application.port.in.ManageAccountUseCase;
import com.klmin.commerce.authservice.auth.domain.SocialProvider;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.time.Clock;
import java.util.Arrays;

/** 내 계정 화면의 소셜 로그인 연결·해제 (ADR 0044 5절). 연결은 회사 로그인을 거쳐 {@link SocialLoginSuccessHandler} 가 끝낸다 */
@RestController
@RequestMapping("/account/identities/{provider}")
class SocialLinkController {

    private final ManageAccountUseCase accounts;
    private final SocialClients clients;
    private final Clock clock;

    SocialLinkController(ManageAccountUseCase accounts, SocialClients clients, Clock clock) {
        this.accounts = accounts;
        this.clients = clients;
        this.clock = clock;
    }

    /** 연결하겠다는 표시를 남긴다. 화면은 이어서 {@code /social/authorization/{provider}} 로 간다 */
    @PostMapping
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void start(@PathVariable String provider, Authentication authentication, HttpServletRequest request) {
        if (!clients.ids().contains(provider)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        }
        SocialLinkIntent.save(request.getSession(), UserPrincipal.require(authentication), provider, clock.instant());
    }

    /** 지금은 끈 회사여도 해제할 수 있다 */
    @DeleteMapping
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void unlink(@PathVariable String provider, Authentication authentication) {
        SocialProvider known = Arrays.stream(SocialProvider.values()).filter(p -> p.id().equals(provider)).findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        accounts.unlinkSocial(UserPrincipal.require(authentication), known);
    }
}
