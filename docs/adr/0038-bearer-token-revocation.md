# ADR 0038. 로그아웃한 로그인의 Bearer access token 을 Gateway 가 바로 거절한다

- 상태: 채택 (2026-12-12, 후속 24. 24-3 [시나리오 28](../scenarios/28-bearer-revocation.md) 로 확인)
- 날짜: 2026-12-12
- 보완: [ADR 0034](0034-backchannel-logout.md) 남는 한계 "Bearer 로 직접 받은 access token 은 Gateway 세션이 없어 끝날 때까지 쓰인다(최대 15분)",
  [ADR 0035](0035-backchannel-logout-retry.md), [인증 재구성 설계](../auth-sas-bff-design.md) 12절

## 배경

Gateway 는 두 가지 인증을 받는다(`GatewaySecurityConfig`).

| 경로 | 토큰이 있는 곳 | 로그아웃하면 |
|---|---|---|
| BFF 세션(화면) | Gateway 세션(`GW_SESSION`) 안. 브라우저는 토큰을 모른다 | Back-Channel Logout 으로 세션을 지워 바로 401 (ADR 0034·0035) |
| Bearer(`Authorization` 헤더) | 호출하는 쪽(시나리오 스크립트의 `scripts` 공개 클라이언트, 나중 모바일·외부 앱) | **아무 일도 없다.** JWKS 서명·만료만 보므로 access token 이 끝날 때까지(최대 15분) 주문·결제 API 가 그대로 열린다 |

ADR 0034 가 "서비스마다 폐기 목록"을 고르지 않은 이유는 BFF 라 토큰이 Gateway 밖으로 나가지 않기 때문이었다. Bearer 경로는 그 전제가 없다.
기기 화면에서 "이 기기 로그아웃"을 눌러도, 그 기기가 Bearer 로 쓰던 토큰은 15분 동안 살아 있다. 토큰을 도둑맞아 로그아웃한 경우가 바로 이 경우다.

지금 Bearer 토큰을 받는 클라이언트는 `scripts` 하나이고 EKS 에서는 꺼 둔다. 그래도 "모바일·외부 앱이 생기면 Bearer 경로로 받는다"(설계 문서 8절)고
남겨 둔 경로라, 로그아웃의 의미가 경로마다 다르면 안 된다.

## 검토한 선택지

| 선택지 | 거절까지 | 요청마다 드는 것 | 문제 |
|---|---|---|---|
| A. 지금 그대로(한계로 적어 둠) | 최대 15분 | 없음 | 도둑맞은 토큰을 끊을 수 없다 |
| B. Bearer 클라이언트만 access token 수명을 짧게(예: 1분) | 최대 1분 | 없음 | 남는다. `scripts` 는 refresh 가 없어(공개 클라이언트) 1분마다 다시 로그인 |
| C. Gateway 가 Bearer 마다 auth-service 에 묻는다(introspection) | 바로 | auth-service 왕복 | auth-service 장애가 Bearer API 장애. ADR 0034 가 같은 이유로 거절 |
| D. 서비스마다 폐기 목록을 Redis 에서 확인 | 바로 | 모든 서비스가 Redis 조회 | 서비스는 Gateway 뒤에만 있다(앞단은 Gateway 로만 넘긴다). 한 곳이면 된다 |
| E. auth-service 가 폐기를 Kafka(`auth.events`)로 알리고 Gateway 가 받는다 | 바로(전달되면) | 없음(메모리 목록) | Gateway 에 Kafka 소비자가 생긴다. 이미 같은 사실(어느 로그인이 끝났는지)을 Back-Channel 로 받고 있다 |
| **F. Gateway 가 이미 받는 Back-Channel Logout 으로 폐기 목록을 Redis 에 남기고, Bearer 만 확인** | 바로(전달되면) | **Bearer 요청만** Redis 조회 1번 | access token 에 `sid` 가 있어야 한다 |

F 를 고른다. 새 통로가 없다: auth-service 는 기기를 끝낼 때 이미 클라이언트마다 logout token(`sid` 또는 `sub`)을 Gateway 에 보내고,
실패하면 access token 수명 안에서 다시 보낸다(ADR 0035). Gateway 는 그것을 받아 세션만 지우고 있었다. 받은 사실을 15분 남겨 두기만 하면 된다.
조회는 Bearer 요청에만 붙고 화면(세션) 요청은 그대로다. Gateway 는 세션·rate limit 으로 이미 요청마다 Redis 를 쓴다.

## 결정

### 1. access token 에도 `sid` 를 넣는다 (auth-service)

- `UserClaimsTokenCustomizer` 가 ID token 에 넣는 것과 **같은 값**(기기 기록의 SSO 세션 id 해시, ADR 0034 결정 2)을 access token 에도 넣는다
- 기기 기록이 없으면(예전 세션) 넣지 않는다. 그 토큰은 아래 2 의 `sub` 기준으로만 끊긴다
- 서비스는 이 클레임을 읽지 않는다. 토큰이 조금 길어질 뿐이다(43자)

### 2. Back-Channel Logout 을 받으면 폐기 사실을 Redis 에 남긴다 (Gateway)

logout token 검증이 끝난 뒤, 세션을 지우기 **전에** 남긴다.

| logout token | 키 | 값 | 보존 |
|---|---|---|---|
| `sid` 있음(기기 하나) | `gateway:bff:revoked:sid:<sid>` | `1` | access token 수명 + 60초(16분) |
| `sid` 없음(그 사용자의 모든 로그인) | `gateway:bff:revoked:sub:<sub>` | logout token 의 `iat`(초). 이미 있으면 큰 값으로 | access token 수명 + 60초(16분) |

- 보존은 받은 때부터 access token 수명 + JWT 만료 허용 오차(60초)다. 그 sid 로 이미 나간 토큰은 로그아웃보다 먼저 만들어졌으므로 그보다 먼저 끝난다.
  허용 오차를 더하는 이유: 서명 검증(`JwtTimestampValidator` 기본값)은 `exp` 뒤 60초까지 토큰을 받으므로, 키가 수명만큼만 남으면 그 사이 폐기한 토큰이 다시 통과한다
- `sid` 는 지운 SSO 세션의 것이라 그 뒤의 로그인과 겹치지 않는다. `sub` 는 겹치므로 시각으로 가른다: 토큰의 `iat` 가 로그아웃 `iat` **이하**면 거절한다.
  두 값 모두 auth-service 시계로 찍힌다(Gateway 시계와 비교하지 않는다). 같은 초에 새로 받은 토큰도 거절되지만 다시 받으면 된다
- 남기기가 Redis 오류로 실패하면 Back-Channel 요청을 실패(5xx)로 끝낸다. 세션도 지우지 않는다. auth-service 가 `sid` 알림을 다시 보낸다(ADR 0035).
  `sid` 없는 알림은 다시 보내지 않으므로(ADR 0035) 그 경우는 지금처럼 15분 한계가 남는다
- 클라이언트마다(`gateway-web`·`gateway-admin`) 같은 알림이 두 번 온다. 같은 키에 같은 값이라 두 번 써도 같다

### 3. Bearer 로 받은 토큰만 폐기 목록을 확인한다 (Gateway)

- `oauth2ResourceServer` 의 `ReactiveJwtDecoder` 를 감싼다: 서명·만료 검증 뒤 `sid` 키가 있거나, `sub` 키의 시각 ≥ 토큰 `iat` 면 `invalid_token` 으로 **401**
  (`WWW-Authenticate: Bearer error="invalid_token"`). 키 두 개를 한 번에 읽는다(`MGET`)
- Redis 를 쓸 수 없으면 **503 + `Retry-After`**(ADR 0036 의 `SessionStoreUnavailableHandler` 그대로). 확인할 수 없을 때 통과시키지 않는다(fail-closed):
  폐기 확인을 끄는 길이 되지 않게. 세션 요청이 Redis 오류면 503 인 것과 같다
- 세션(BFF) 요청은 확인하지 않는다. 세션 안의 토큰은 세션을 지우면 같이 사라진다(ADR 0034). Gateway 가 서비스로 붙이는 토큰도 확인하지 않는다
- 서비스는 그대로 JWKS 로만 검증한다(D 를 고르지 않음). 서비스는 앞단에 노출되지 않는다(compose·helm 모두 Gateway 만 연다)

### 4. 시나리오 28 로 확인한다

`scripts` 클라이언트로 같은 사용자의 Bearer 토큰 두 개(기기 두 개)를 받아 둘 다 API 200 → 한 기기를 로그아웃 → 그 토큰만 바로 401, 다른 기기 토큰은 200.
Gateway 세션(BFF) 로그인도 함께 끝나는지(ADR 0034 시나리오와 같은 결과) 같은 스크립트에서 본다. compose CI 에 넣는다.

## 결과

- 기기를 로그아웃하면 Bearer 로 쓰던 그 기기의 토큰도 다음 요청부터 401 이다. 설계 문서 12절의 마지막 "최대 15분" 한계가 Bearer 경로에서도 사라진다
- Bearer 요청마다 Redis `MGET` 한 번. 화면 요청은 그대로
- Redis 키가 로그아웃마다 하나 는다(15분 뒤 사라짐)
- 남는 한계
  - Back-Channel 전달이 access token 수명 안에 끝내 실패하면 그 토큰은 예전처럼 끝날 때까지 쓰인다(ADR 0035 와 같은 상한)
  - `sid` 없는 로그아웃(기기 기록 없는 예전 세션)은 다시 보내지 않으므로, 첫 전달이 실패하면 남는다
  - refresh token 재사용 탐지(ADR 0031)로 인가 기록을 지울 때는 알리지 않는다(ADR 0034 와 같다). Bearer 클라이언트(`scripts`)는 refresh 가 없다
  - 서비스에 직접 닿는 토큰은 확인하지 않는다(서비스가 앞단에 노출되지 않는다는 전제)

## 진행

24-0 이 ADR(PR #234) → 24-1 access token `sid`(auth-service, PR #235) → 24-2 Gateway 폐기 목록·Bearer 확인(PR #236) → 24-3 시나리오 28, compose CI

## 구현 메모

- Gateway `BearerRevocations`: Back-Channel 처리기 앞에 남기기(`recorder()`), Bearer 검증기 감싸기(`checking()`). `sub` 시각은 Lua 로 큰 값만 남긴다
- 보존은 access token 수명(`AUTH_ACCESS_TOKEN_TTL`, 기본 15분) + 60초. 24-2 리뷰에서 Spring 의 JWT 만료 허용 오차(`exp` 뒤 60초)를 빠뜨린 것과, compose 가 수명 변수를 auth-service 에만 넘겨 수명을 늘리면 Gateway 보존이 짧아지던 것을 고쳤다(compose 는 둘에 같은 값, helm 은 둘 다 기본 15분)
- 거절은 `BadJwtException` → 401 `invalid_token`, 지표 `gateway.bearer.revoked`. Redis 오류는 `JwtException` 이 아니라 그대로 올라가 503
- 시나리오 28 은 매번 새 사용자로 가입한다(시드 사용자의 로그인을 끝내면 같은 CI 의 다른 시나리오가 캐시한 토큰이 끊긴다)
