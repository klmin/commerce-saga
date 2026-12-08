package com.klmin.commerce.authservice.auth.adapter.in.oauth;

import com.klmin.commerce.authservice.auth.application.port.in.RefreshTokenReuseUseCase;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.security.oauth2.core.OAuth2RefreshToken;
import org.springframework.security.oauth2.server.authorization.OAuth2Authorization;
import org.springframework.security.oauth2.server.authorization.OAuth2AuthorizationService;
import org.springframework.security.oauth2.server.authorization.OAuth2TokenType;

import java.time.Instant;

/**
 * refresh token 회전(SAS {@code reuseRefreshTokens=false})에 재사용 감지와 절대 수명을 붙인다 (ADR 0031).
 * <ul>
 *   <li>갱신으로 인가 기록의 refresh token 이 바뀌면 옛 토큰을 기억한다</li>
 *   <li>SAS 가 refresh token 으로 인가 기록을 찾지 못했는데 그것이 기억한 옛 토큰이면, 누군가 이미 바뀐 토큰을 쓴 것이다.
 *       정상 클라이언트(Gateway)는 늘 최신 토큰만 쓰므로 탈취로 보고 그 인가 기록을 지운다. 그 로그인의 최신 refresh token 도
 *       함께 끊겨 공격자도 사용자도 더 갱신할 수 없다(사용자는 다시 로그인). 응답은 SAS 그대로 {@code invalid_grant}</li>
 *   <li>새 refresh token 의 만료를 바뀌기 전 토큰의 만료보다 늦추지 않는다. 회전해도 로그인부터 {@code refresh-token-ttl} 이
 *       절대 상한이다(회전 전과 같은 수명)</li>
 * </ul>
 * SAS 는 같은 refresh token 이 동시에 두 번 오면 둘 다 회전할 수 있다(늦게 저장한 쪽이 이긴다). 그러면 진 쪽이 받은 토큰이
 * 다음에 재사용으로 걸린다. Gateway 가 세션마다 갱신을 하나로 묶어 정상 흐름에서는 생기지 않는다(ADR 0031)
 */
final class RefreshTokenReuseDetectingAuthorizationService implements OAuth2AuthorizationService {

    private final OAuth2AuthorizationService delegate;
    private final ObjectProvider<RefreshTokenReuseUseCase> reuse;

    RefreshTokenReuseDetectingAuthorizationService(OAuth2AuthorizationService delegate,
                                                   ObjectProvider<RefreshTokenReuseUseCase> reuse) {
        this.delegate = delegate;
        this.reuse = reuse;
    }

    @Override
    public void save(OAuth2Authorization authorization) {
        OAuth2Authorization.Token<OAuth2RefreshToken> next = authorization.getRefreshToken();
        if (next == null) {
            delegate.save(authorization);
            return;
        }
        OAuth2Authorization existing = delegate.findById(authorization.getId());
        OAuth2Authorization.Token<OAuth2RefreshToken> previous = existing == null ? null : existing.getRefreshToken();
        if (previous == null || previous.getToken().getTokenValue().equals(next.getToken().getTokenValue())) {
            delegate.save(authorization);
            return;
        }
        // 옛 토큰을 먼저 기억한다. 기억이 실패하면(Redis 장애) 인가 기록을 바꾸지 않아 클라이언트가 옛 토큰으로 다시 갱신할 수 있다.
        // 반대 순서면 DB 에는 새 토큰이 들어갔는데 응답은 실패라 그 로그인은 더 갱신할 수 없다(JDBC 저장소는 트랜잭션 밖).
        // 기억한 뒤 저장이 실패해도 옛 토큰은 아직 인가 기록에 있어 재사용으로 걸리지 않는다
        reuse.getObject().rotated(authorization.getId(), previous.getToken().getTokenValue(),
                previous.getToken().getExpiresAt());
        delegate.save(capped(authorization, next, previous.getToken().getExpiresAt()));
    }

    private static OAuth2Authorization capped(OAuth2Authorization authorization,
                                              OAuth2Authorization.Token<OAuth2RefreshToken> next, Instant limit) {
        OAuth2RefreshToken token = next.getToken();
        if (limit == null || token.getExpiresAt() == null || !token.getExpiresAt().isAfter(limit)) {
            return authorization;
        }
        OAuth2RefreshToken capped = new OAuth2RefreshToken(token.getTokenValue(), token.getIssuedAt(), limit);
        return OAuth2Authorization.from(authorization)
                .token(capped, metadata -> metadata.putAll(next.getMetadata()))
                .build();
    }

    @Override
    public void remove(OAuth2Authorization authorization) {
        delegate.remove(authorization);
    }

    @Override
    public OAuth2Authorization findById(String id) {
        return delegate.findById(id);
    }

    @Override
    public OAuth2Authorization findByToken(String token, OAuth2TokenType tokenType) {
        OAuth2Authorization found = delegate.findByToken(token, tokenType);
        if (found != null || !(tokenType == null || OAuth2TokenType.REFRESH_TOKEN.equals(tokenType))) {
            return found;
        }
        reuse.getObject().detectReuse(token).map(delegate::findById).ifPresent(delegate::remove);
        return null;
    }
}
