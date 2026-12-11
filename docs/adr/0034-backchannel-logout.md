# ADR 0034. 로그아웃한 기기의 Gateway 세션을 OIDC Back-Channel Logout 으로 바로 끝낸다

- 상태: 채택 (2026-12-10, 후속 21-2). 실패한 전달을 다시 보내기는 [ADR 0035](0035-backchannel-logout-retry.md)(후속 22)
- 날짜: 2026-12-10
- 보완: [ADR 0017](0017-auth-sas-gateway-bff-spa.md) "SSO 로그아웃", [인증 재구성 설계](../auth-sas-bff-design.md) 12절 "이미 나간 access token 은 최대 15분 유효", [시나리오 19](../scenarios/19-sso-logout-devices.md) 설계 메모 "다른 기기 로그아웃의 한계"

## 배경

기기 화면에서 다른 기기를 로그아웃하면 auth-service 는 그 브라우저의 SSO 세션과 인가 기록(refresh token)을 지운다. 그러나 그 브라우저의
**Gateway 세션**(`GW_SESSION`, 안에 access token)은 Gateway 소유라 그대로 남는다. 그래서

- 로그아웃된 기기는 access token 이 끝날 때까지(최대 15분) 주문·결제 API 를 계속 부른다. 그 뒤 refresh 가 거절되어야 세션이 끝난다
- 같은 기기의 다른 화면(호스트 방식에서 관리자 화면은 Gateway 세션이 따로다)도 한 화면에서 로그아웃한 뒤 15분까지 남는다

브라우저는 토큰을 모른다(BFF). access token 은 Gateway 세션 안에만 있으므로, **그 세션을 지우면 그 기기의 access token 은 더 쓰일 곳이 없다.**
서비스마다 토큰 폐기 목록을 확인하게 할 필요가 없다.

## 결정

### 1. auth-service 가 기기를 끝낼 때 Gateway 에 OIDC Back-Channel Logout 을 보낸다

[OpenID Connect Back-Channel Logout 1.0](https://openid.net/specs/openid-connect-backchannel-1_0.html) 그대로 한다.

- 언제: 다른 기기 로그아웃(하나·모두), 이 기기의 OIDC 로그아웃(`/connect/logout`), 기기 id 없는 예전 세션의 로그아웃(그 사용자 전체)
- 무엇을: 클라이언트(`gateway-web`·`gateway-admin`)마다 logout token(JWT)을 `POST <backchannel-logout-uri>` 에 `logout_token=` 폼으로 보낸다
  - `iss` = 공개 issuer, `aud` = 클라이언트 id, `iat`, `exp`(2분), `jti`, `events` = `{"http://schemas.openid.net/event/backchannel-logout": {}}`,
    `sub` = userId, `sid` = 그 기기의 SSO 세션 식별자(아래 2). 기기 id 없는 로그아웃은 `sid` 없이 `sub` 만(그 사용자의 모든 Gateway 세션)
  - 헤더 `typ: logout+jwt`, access·ID token 과 같은 키로 서명(RS256). Gateway 는 이미 읽는 auth-service JWKS 로 검증한다
- 주소: 클라이언트 설정 `backchannel-logout-uri`(`GATEWAY_INTERNAL_URL` + `/logout/connect/back-channel/<클라이언트 id>`). 내부 주소다
- **실패해도 로그아웃은 성공이다.** 연결 1초·응답 2초 제한으로 한 번 보내고, 실패는 로그와 지표(`auth_backchannel_logout_total{client,result}`)로만
  남긴다. 그 기기의 SSO 세션·refresh token 은 이미 지웠으므로 Gateway 세션은 예전처럼 access token 이 끝나면(최대 15분) 끝난다

### 2. ID token 의 `sid` 는 기기의 SSO 세션 id 해시로 늘 넣는다

Gateway 는 로그인할 때 받은 ID token 의 `sid` 로 "이 SSO 세션 = 이 Gateway 세션들"을 기억한다.

- SAS 는 `sid` 를 SSO 세션 id 의 SHA-256(base64url)로 만들지만, 세션 목록을 Pod 메모리(`SessionRegistryImpl`)에서 찾아 인가 요청과
  토큰 교환이 다른 Pod 로 가거나 재시작 뒤면 빠진다
- 그래서 토큰을 만들 때(`UserClaimsTokenCustomizer`) 인가 기록의 `device_id` 로 기기 기록의 SSO 세션 id 를 찾아 **같은 식으로** 넣는다.
  값이 SAS 와 같으므로 SAS 의 OIDC 로그아웃(`id_token_hint` 의 `sid` 확인)은 그대로 통과한다. 기기 기록이 없으면(예전 세션) SAS 값 그대로
- 로그아웃 때 보내는 `sid` 도 같은 함수로 기기 기록의 세션 id 에서 만든다. SSO 세션이 이미 끝났어도(30분 유휴) 기기 기록에 세션 id 가 남아 있다

### 3. Gateway 는 Spring Security 의 Back-Channel Logout 을 쓰고, 세션 목록은 Redis 에, 지우기는 세션 저장소에서 바로

- `oidcLogout().backChannel()`: `POST /logout/connect/back-channel/{registrationId}` 가 logout token 을 검증한다
  (서명, `iss` = 등록의 issuer, `aud` 에 클라이언트 id, `events`, `iat`·`jti`, `sid` 나 `sub`, `nonce` 없음, `typ`)
- **SSO 세션 ↔ Gateway 세션 목록을 Redis 에 둔다**(`RedisOidcSessionRegistry`). 기본(메모리)은 Pod 마다 달라 다른 Pod 로 간 logout 이
  세션을 못 찾는다. 키: `gateway:bff:oidc:session:<Gateway 세션 id>`(sid·sub·iss), `gateway:bff:oidc:sid:<sid>`·`gateway:bff:oidc:sub:<sub>`
  (Gateway 세션 id 집합). 로그인 때 넣고(세션 id 가 바뀌면 따라 바꾸고), 로그아웃·세션 무효화 때 뺀다. 보존은 로그인 최대 수명(14일)
- **지우기는 세션 저장소에서 바로 한다**(`ReactiveSessionRepository.deleteById`). Spring 의 기본 처리기는 찾은 세션마다 그 세션 쿠키를 실어
  자기 `/logout` 을 HTTP 로 다시 부르는데, 쿠키 이름(`GW_SESSION`)·주소·CSRF 를 맞춰야 하고 앞단 뒤에서는 자기 주소가 분명하지 않다
- 모양이 틀린 토큰은 400 이다. Spring Security 7.2 는 `events` 가 없는 토큰에서 검증 오류 대신 예외를 던져 500 이 되므로, 이 경로에서만 그 경우를 400 으로 바꾼다(`BackChannelLogoutErrorFilter`)
- 일치: `sid` 가 있으면 그 sid 의 세션 중 `sub`·`iss` 가 같은 것, 없으면 그 `sub` 의 세션 모두. 한 SSO 세션의 두 화면(경로 방식은 같은
  Gateway 세션, 호스트 방식은 따로)이 함께 끝난다: 기기 = 브라우저이므로 맞다
- 앞단에서 이 경로는 보이지 않게 한다. Caddy 는 `/logout` 만 정확히 넘기고, k8s edge 는 `/logout` 을 접두어가 아니라 정확히(Exact) 넘긴다.
  밖에서 닿더라도 auth-service 가 서명한 토큰이 있어야 하므로 할 수 있는 일은 이미 끝난 로그아웃을 되풀이하는 것뿐이다

## 고른 이유 (다른 방법)

| 방법 | 안 고른 이유 |
|---|---|
| access token 수명을 줄인다(예: 1분) | 갱신이 15배 잦아진다(SAS·Redis 잠금 부하). 그래도 1분은 남는다 |
| 서비스마다 폐기 목록(jti·sid denylist)을 Redis 에서 확인 | 모든 서비스·모든 요청에 Redis 조회가 붙는다. BFF 라 토큰이 Gateway 밖으로 안 나가므로 Gateway 세션만 끝내면 된다 |
| Kafka 이벤트(`auth.events`)로 Gateway 에 알린다 | 서비스 간 상태 변경은 메시지로 한다는 규칙(ADR 0000)에 맞지만, Gateway 는 도메인 서비스가 아니라 IdP 의 RP 이고 이 일은 OIDC 표준 프로토콜이 있다. Gateway 에 Kafka 소비자·설정이 새로 붙는다. 실패해도 15분 상한이 남아 꼭 전달할 필요가 낮다 |
| Gateway 가 요청마다 SAS 에 세션이 살아 있는지 묻는다(introspection) | 요청마다 auth-service 왕복. auth-service 장애가 모든 API 장애가 된다 |

## 결과

- 다른 기기를 로그아웃하면 그 기기의 다음 API 는 바로 401(로그인 화면). 이 기기에서 로그아웃하면 같은 브라우저의 다른 화면 세션도 끝난다
- Gateway 에 세션 목록 키가 세션마다 3개 는다(14일 보존, 세션을 지울 때 함께 뺀다)
- 남는 한계
  - Bearer 로 직접 받은 access token(시나리오 스크립트·나중 외부 앱)은 Gateway 세션이 없어 끝날 때까지 쓰인다(최대 15분)
  - Back-Channel 전달이 실패하면 예전처럼 최대 15분 → 후속 22 에서 access token 수명 안에서 다시 보낸다([ADR 0035](0035-backchannel-logout-retry.md))
  - Gateway 세션을 지우는 순간 그 세션으로 처리 중이던 요청은 끝까지 간다(이미 붙인 토큰으로). 그 요청이 끝에 세션을 저장하면 지운
    세션이 바뀐 속성만으로 다시 생길 수 있는데, 로그인 정보가 없으면 다음 요청이 401 이고, 갱신 직후라 로그인 정보까지 다시 쓰였다면
    refresh token 은 이미 지워져 그 access token 이 끝날 때(최대 15분) 끝난다
  - refresh token 재사용 탐지(ADR 0031)로 인가 기록을 지울 때는 보내지 않는다(그 Gateway 세션의 다음 갱신이 거절되어 끝난다)
