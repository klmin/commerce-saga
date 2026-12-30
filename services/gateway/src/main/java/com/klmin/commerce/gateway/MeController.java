package com.klmin.commerce.gateway;

import java.net.URI;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

/**
 * 화면(SPA)이 지금 로그인한 사용자를 알 때 쓴다 (5-3, ADR 0017). SPA 는 토큰을 모르므로 BFF 세션의 사용자를 여기서 읽는다.
 * 로그인하지 않았으면 다른 {@code /api/**} 처럼 401({@link GatewaySecurityConfig}) → SPA 가 로그인을 시작한다.
 * 닉네임만 SAS 의 지금 값이다({@link CurrentNickname}).
 * 서비스로 넘기지 않고 Gateway 가 답한다(어노테이션 컨트롤러가 Gateway 라우트보다 먼저 맞는다).
 * 역할은 메뉴를 보이고 숨기는 데만 쓴다. 권한 검사는 Gateway·서비스가 토큰으로 한다
 */
@RestController
class MeController {

    private final String devicesUrl;
    private final String accountUrl;
    private final String shopUrl;
    private final CurrentNickname nicknames;

    MeController(BffProperties properties, CurrentNickname nicknames) {
        this.nicknames = nicknames;
        // 로그인 기기 화면 (인증 화면 /devices, 후속 5-6). SSO 로그인돼 있으면 바로, 아니면 로그인을 거쳐 연다
        this.devicesUrl = properties.issuer() + "/sessions/login";
        // 내 계정 화면 (인증 화면 /my-account, ADR 0044)
        this.accountUrl = properties.accountPage() ? properties.issuer() + "/account/login" : null;
        // 사용자 화면. 홈은 로그인하지 않아도 보여 스스로 로그인하지 않으므로, 로그인 시작 주소로 보내 SSO 로 로그인된 채 홈에 닿게 한다
        this.shopUrl = URI.create(properties.webHome())
                .resolve("/oauth2/authorization/" + BffLoginFlow.AUTO)
                .toString();
    }

    @GetMapping("/api/me")
    Mono<Me> me(Authentication authentication, ServerWebExchange exchange) {
        UUID userId = userId(authentication.getName());
        List<String> roles = authentication.getAuthorities().stream()
                .map(GrantedAuthority::getAuthority)
                .filter(a -> a != null && a.startsWith("ROLE_"))
                .map(a -> a.substring("ROLE_".length()))
                .distinct()
                .sorted()
                .toList();
        return nicknames
                .of(authentication, exchange)
                .switchIfEmpty(Mono.fromSupplier(() -> claim(authentication, OidcUser::getNickName)))
                .map(Optional::of)
                .defaultIfEmpty(Optional.empty())
                .map(nickname -> new Me(
                        userId,
                        claim(authentication, OidcUser::getPreferredUsername),
                        nickname.orElse(null),
                        roles,
                        devicesUrl,
                        accountUrl,
                        shopUrl));
    }

    /** 토큰의 sub 는 auth-service 가 정한 userId(UUID) 다. 아니면 이 Gateway 가 받을 토큰이 아니므로 401 */
    private static UUID userId(String sub) {
        try {
            return UUID.fromString(sub);
        } catch (IllegalArgumentException e) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "sub 가 userId 가 아니다");
        }
    }

    /** ID 토큰의 값. Bearer 토큰으로 부르거나 이 클레임이 생기기 전에 로그인한 세션이면 null */
    private static String claim(Authentication authentication, Function<OidcUser, String> claim) {
        return authentication.getPrincipal() instanceof OidcUser user ? claim.apply(user) : null;
    }

    /** nickname: 화면에 보일 이름. devicesUrl·accountUrl: 로그인 기기·내 계정 화면을 여는 주소(내 계정을 끈 환경은 null). shopUrl: 사용자 화면으로 가는 주소. 화면은 다른 화면의 주소를 모르므로 Gateway 가 알려 준다 */
    record Me(
            UUID userId,
            String loginId,
            String nickname,
            List<String> roles,
            String devicesUrl,
            String accountUrl,
            String shopUrl) {}
}
