# 시나리오 28. 기기를 로그아웃하면 그 로그인의 Bearer 토큰도 바로 끊긴다 (후속 24)

화면(BFF 세션)은 기기를 로그아웃하면 Back-Channel Logout 으로 Gateway 세션이 지워져 바로 401 이다(ADR 0034·0035).
Bearer 로 직접 받은 access token(시나리오 스크립트의 `scripts` 클라이언트, 나중 외부 앱)은 Gateway 가 서명·만료만 보므로 최대 15분 그대로 쓰였다.
[ADR 0038](../adr/0038-bearer-token-revocation.md) 으로 access token 에 기기 `sid` 를 넣고(24-1), Gateway 가 받은 Back-Channel Logout 을
Redis 폐기 목록에 남겨 Bearer 요청만 확인하게 했다(24-2). 이 시나리오는 실제 스택에서 기기 API 로 로그아웃하며 그것을 확인한다.

| | 확인하는 것 |
|---|---|
| 28a 기기 둘 | 새로 가입한 사용자로 기기 둘(phone·laptop)에 스크립트 클라이언트로 로그인(인가 코드 + PKCE). 두 Bearer 토큰 모두 `GET /api/orders` 200 |
| 28b 기기 하나 로그아웃 | laptop 의 SSO 세션으로 기기 API `DELETE /sessions/{phone}`(CSRF 헤더) → 204. 기다리지 않고 phone 토큰은 401 + `WWW-Authenticate: Bearer error="invalid_token"`, laptop 토큰은 200 |
| 28c 다른 기기 모두 로그아웃 | 화면으로도 로그인(browser, BFF 세션) 200 → laptop 에서 `DELETE /sessions` → browser 세션 401(ADR 0034 그대로), laptop 토큰 200, phone 토큰은 여전히 401 |

사용자는 실행마다 새로 가입한다(`bearer_<시각>_<난수>`). 시드 사용자를 쓰면 같은 CI 의 다른 시나리오가 캐시한 토큰·로그인을 끝낸다.
phone 의 기기 id 는 phone 의 SSO 세션으로 본 "지금 기기"다(가입도 로그인 기기 하나를 남기므로 laptop 에서 고르지 않는다).

## 재현

```bash
COMPOSE="docker compose -f infra/docker-compose.yml -f infra/docker-compose.app.yml"
$COMPOSE up -d --build --wait
BASE_URL=http://localhost AUTH_URL=http://auth.localhost bash scripts/smoke-bearer-revocation.sh
```

스크립트(`scripts/smoke-bearer-revocation.sh`)는 compose CI(호스트 방식)에서 BFF 로그인 스모크 다음, Redis 장애(시나리오 27) 앞에 돈다.
기기 로그인은 `scripts/lib/auth.sh` 의 `user_token_in`(SSO 세션 쿠키를 jar 에 남기는 `user_token`), 화면 로그인은 `scripts/lib/bff.sh`.

## 결과

2026-12-12 로컬 compose(호스트 방식)에서 28a~28c 모두 통과(1.9초).

```
== 28a. 새 사용자 bearer_1797079560_3533 로 기기 둘(Bearer)
  ok  phone Bearer → 200
  ok  laptop Bearer → 200
== 28b. laptop 에서 phone 로그아웃 → phone 의 토큰만 바로 401
  ok  DELETE /sessions/{phone} → 204
  ok  phone Bearer (로그아웃한 기기) → 401
  ok  WWW-Authenticate: invalid_token
  ok  laptop Bearer (그대로) → 200
== 28c. 화면(BFF 세션) 로그인 → laptop 에서 다른 기기 모두 로그아웃
  ok  browser 세션 → 200
  ok  DELETE /sessions (다른 기기 모두) → 204
  ok  browser 세션 (로그아웃한 기기) → 401
  ok  laptop Bearer (이 기기) → 200
  ok  phone Bearer (여전히) → 401
PASS: 시나리오 28 (기기 로그아웃 → 그 로그인의 Bearer 토큰·화면 세션 바로 끝남)
```

Back-Channel 알림은 로그아웃 요청 안에서 보내므로(ADR 0034) `DELETE` 가 204 로 끝난 때 폐기 목록에 이미 있다. 스크립트는 기다리거나 다시 묻지 않는다.

Redis 를 쓸 수 없을 때(Bearer 확인은 503, 폐기 목록에 남기지 못한 Back-Channel 은 실패로 답해 auth-service 가 다시 보냄)와
`sid` 없는 로그아웃(그 시각까지 나간 그 사용자의 토큰 모두), 늦게 닿은 예전 로그아웃이 시각을 되돌리지 않는 것, 폐기 표시를 access token 수명 +
JWT 만료 허용 오차(60초)만큼 남기는 것은 Gateway 테스트(`GatewayBffTest`·`SessionStoreUnavailableTest`)가 본다.
