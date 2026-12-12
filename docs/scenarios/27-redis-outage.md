# 시나리오 27. Redis(세션 저장소)가 다시 뜨거나 멈춰도 로그인이 끝나지 않는다 (후속 23)

Gateway 의 BFF 세션, auth-service 의 SSO 세션·로그인 실패 횟수는 Redis 에 있다. Redis 가 다시 뜨면 모두 다시 로그인해야 했고,
멈춘 동안은 500 이었다. [ADR 0036](../adr/0036-redis-session-durability.md) 으로 AOF + 볼륨(23-1)과 멈춘 동안 503 + `Retry-After`(23-2)를
넣었고, 이 시나리오는 실제 Redis 를 멈추고 되살리며 그 둘을 함께 확인한다.

| | 확인하는 것 |
|---|---|
| 27a 재시작 | Redis 를 다시 띄워도 같은 세션 쿠키로 `/api/me`·`/api/points/me` 200 (AOF 가 세션을 되살린다) |
| 27b 멈춘 동안 | 로그인 사용자 `/api/me`·`/api/points/me` 는 503 + `Retry-After: 5`·`Cache-Control: no-store`, Problem Details(`type` = `urn:commerce-saga:problem:session-store-unavailable`). 세션 쿠키를 지우거나 바꾸지 않는다. 비로그인 검색은 200(세션을 읽지 않고, rate limit 은 Redis 오류면 통과) |
| 27c 복구 | 되살리면 다시 로그인하지 않고 같은 쿠키로 200 |
| 27d 로그인 | 멈춘 동안 로그인 시작(Gateway)·CSRF·폼 로그인(auth-service)은 503 이고 로그인되지 않는다(잠금을 확인할 수 없으면 통과시키지 않는다, fail-closed). 로그인 실패 횟수는 Redis 를 다시 띄워도 남는다: 재시작 전 4번 + 뒤 1번 틀리면 맞는 비밀번호도 `locked` |

## 재현

```bash
COMPOSE="docker compose -f infra/docker-compose.yml -f infra/docker-compose.app.yml"
$COMPOSE up -d --build --wait
REDIS_STOP="$COMPOSE stop redis" REDIS_START="$COMPOSE start redis" BASE_URL=http://localhost bash scripts/smoke-redis-outage.sh
```

스크립트(`scripts/smoke-redis-outage.sh`)는 compose CI(호스트 방식)에서 BFF 로그인 스모크 다음에 돈다. 로그인 흐름은
`scripts/smoke-bff-login.sh` 와 같은 `scripts/lib/bff.sh` 를 쓴다. 27d 는 `user4` 를 이 IP 에서 15분 동안 잠근다(아이디 전체 문턱 30 에는 닿지 않는다).
k8s kind CI 는 지금처럼 Redis Pod 를 지우고 다시 띄운 뒤 세션이 남는지(27a, PVC)를 `smoke-bff-login.sh` 의 `REDIS_RESTART` 로 본다.

## 결과

RESULTS_PLACEHOLDER
