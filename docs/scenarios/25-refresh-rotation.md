# 시나리오 25. refresh token 회전·재사용 감지·같은 세션의 동시 갱신 (후속 19)

refresh token 을 갱신마다 바꾸고([ADR 0031](../adr/0031-refresh-token-rotation.md)) 옛 토큰이 오면 그 로그인을 끊는다. Gateway 는 같은
BFF 세션의 갱신을 Redis 잠금으로 하나로 묶어, 화면이 API 여럿을 한 번에 불러도 세션이 끝나지 않는다.

| | 확인하는 것 |
|---|---|
| 25a 회전 | 갱신하면 새 refresh token 이 오고, 그것으로 다음 갱신이 된다. 역할 변경이 새 access token 에 반영된다 |
| 25b 절대 수명 | 회전해도 refresh token 만료는 로그인 때 정해진 시각(로그인 + 14일) 그대로다 |
| 25c 재사용 감지 | 이미 바뀐 옛 refresh token 으로 갱신하면 `invalid_grant` 이고 그 로그인(인가 기록)이 지워져 최신 refresh token 도 거절된다. 다른 로그인(기기)은 그대로. 모르는 토큰은 거절만 한다 |
| 25d 동시 갱신 | 토큰이 끝날 때 같은 세션의 API 여럿이 동시에 와도 SAS 갱신은 한 번이고 모두 200, 옛 토큰을 SAS 에 내는 요청이 없다. 새 토큰의 수명이 짧아(만료 허용 오차보다) 늘 "곧 끝남"이어도 기다린 요청은 바뀐 토큰을 쓴다 |
| 25e 잠금 실패 | 다른 요청의 갱신이 끝나지 않으면(10초) 직접 갱신, 앞 요청의 갱신이 거절돼 클라이언트가 사라지면 직접 갱신해 거절을 그대로(401), Redis 잠금이 안 되면 잠금 없이 갱신. 갱신이 거절돼도 잠금은 풀린다 |

## 재현·근거

| | 어디서 | 무엇을 |
|---|---|---|
| 25a·25b·25c | `services/auth-service` `OAuthFlowIntegrationTest` (Postgres + Redis, CI) | 실제 SAS 로 인가 코드 → 갱신 두 번(토큰이 매번 다름, 만료 그대로), 옛 토큰 → 400 → 최신 토큰도 400, 다른 로그인 200, 모르는 토큰 400 뒤 정상 토큰 200 |
| 25b·25c | `RefreshTokenReuseDetectingAuthorizationServiceTest`, `RefreshTokenReuseServiceTest` | 저장 때 바뀐 토큰만 기억(해시, 남은 수명만큼), 새 만료를 처음 만료로 자름, 옛 토큰 → 그 기록 삭제(토큰 종류를 몰라도), 다른 종류·모르는 토큰은 그대로, 재사용 메트릭 |
| 25d | `services/gateway` `GatewayBffTest` (Redis, CI) | 회전하는 가짜 SAS(갱신 300ms, 옛 토큰 거절)로 API 10개 동시 → 모두 200, 갱신 1번, 옛 토큰 0번, 다음 갱신도 됨. 수명 30초(허용 오차 60초 안) 토큰으로 6개 동시 → 모두 200 |
| 25d·25e | `SingleFlightAuthorizedClientManagerTest` | 쓸 만한 토큰은 잠금 없음, 잠금 잡고 갱신·해제, 요청이 끊겨도 갱신·저장·해제까지, 가져다 쓴 토큰은 세션 사본에 넣지 않음, 그새 갱신됐으면 그 토큰, 기다렸다 바뀐 토큰(남의 잠금은 건드리지 않음, 저장소 읽기가 폴링 간격보다 느려도), 시간 초과·사라짐·Redis 오류면 직접 갱신, 거절돼도 잠금 해제, refresh token 없으면 묶지 않음 |
| 25d | CI `compose` (`scripts/smoke-bff-login.sh`, access token 45초) | 실제 SAS·Gateway·Redis 로 로그인 뒤 같은 세션으로 API 8개 동시 두 번 → 모두 200, 그 뒤 `/api/me` 200 (매 요청이 회전을 거친다) |

메트릭: auth-service `auth_refresh_token_reuse_total`, Gateway `gateway_bff_token_refresh_total{result="refreshed|reused|wait_timeout|lock_unavailable"}`.
