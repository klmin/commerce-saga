# 시나리오 27. Redis(세션 저장소)가 다시 뜨거나 멈춰도 로그인이 끝나지 않는다 (후속 23)

Gateway 의 BFF 세션, auth-service 의 SSO 세션·로그인 실패 횟수는 Redis 에 있다. Redis 가 다시 뜨면 모두 다시 로그인해야 했고,
멈춘 동안은 500 이었다. [ADR 0036](../adr/0036-redis-session-durability.md) 으로 AOF + 볼륨(23-1)과 멈춘 동안 503 + `Retry-After`(23-2)를
넣었고, 이 시나리오는 실제 Redis 를 멈추고 되살리며 그 둘을 함께 확인한다.

| | 확인하는 것 |
|---|---|
| 27a 재시작 | Redis 를 다시 띄워도 같은 세션 쿠키로 `/api/me`·`/api/points/me` 200 (AOF 가 세션을 되살린다) |
| 27b 멈춘 동안 | 로그인 사용자 `/api/me`·`/api/points/me` 는 503 + `Retry-After: 5`·`Cache-Control: no-store`, Problem Details(`type` = `urn:commerce-saga:problem:session-store-unavailable`). 세션 쿠키를 지우거나 바꾸지 않는다. 비로그인 검색은 200(세션을 읽지 않고, rate limit 은 Redis 오류면 통과) |
| 27c 복구 | 되살리면 다시 로그인하지 않고 같은 쿠키로 200 |
| 27d 로그인 | 멈춘 동안 로그인 시작(Gateway)·CSRF·폼 로그인(auth-service)은 15초 안에 503 이고 로그인되지 않는다(잠금을 확인할 수 없으면 통과시키지 않는다, fail-closed). 로그인한 화면에서 로그인을 다시 시작해도 세션 쿠키를 바꾸지 않는다. 로그인 실패 횟수는 Redis 를 다시 띄워도 남는다: 재시작 전 4번 + 뒤 1번 틀리면 맞는 비밀번호도 `locked` |
| 27e IP 변경 | Redis 컨테이너를 새로 만들어 IP 가 바뀌어도(이미지 교체 배포) 새 주소로 바로 다시 붙어, 같은 쿠키로 200 |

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

2026-12-12 로컬 compose(호스트 방식, CI 와 같은 `AUTH_ACCESS_TOKEN_TTL=45s`)에서 27a~27d 모두 통과(28초).

```
== (a) Redis 를 다시 띄워도 같은 세션으로 /api/me
   세션이 남았다
== (b) 멈춘 동안: 로그인 사용자는 503, 비로그인 조회는 200
   /api/me·/api/points/me 503 + Retry-After, 쿠키 그대로, 비로그인 검색 200
== (d) 멈춘 동안: 로그인을 시작하지도 통과시키지도 않는다
   로그인 시작·CSRF·폼 로그인 503
== (c) 되살리면 같은 쿠키로 /api/me
   다시 로그인하지 않고 200
== (d) 로그인 실패 횟수는 Redis 를 다시 띄워도 남는다 (user2, 문턱 5)
   재시작 전 4번 + 뒤 1번 = 잠김
OK: Redis 장애 (시나리오 27)
```

**찾아서 고친 것: auth-service 의 503 이 2~3분 뒤에 나갔다.** 처음 실행은 5분 31초가 걸렸다. Gateway 는 Redis 명령 타임아웃을 2초로 둬
2초 안에 503 을 냈지만, auth-service 는 설정이 없어 Lettuce 기본값(60초)이었고 요청 하나가 Redis 를 두세 번 불러 `/csrf` 180초,
`POST /login` 120초 뒤에야 503 이 나갔다. 그동안 로그인 화면은 멈춰 있다. 23-2 의 `SessionStoreUnavailableIntegrationTest` 는 Redis 를 아무도
듣지 않는 포트로 가리켜 연결이 바로 거절되므로 이 경우를 보지 못했다(컨테이너를 멈추면 연결 시도·명령이 타임아웃까지 기다린다).
auth-service 도 Gateway 와 같게 `spring.data.redis.timeout`·`connect-timeout` 2초로 두고(`/csrf` 6초, `POST /login` 4초), 스크립트는
503 을 15초 안에 받지 못하면 실패하게 해 다시 길어지면 CI 가 잡는다.

**찾아서 고친 것: 되살린 직후 가끔 로그아웃됐다(2026-12-13).** CI 에서 가끔 `FAIL: Redis 복구 뒤 /api/points/me → 401` 이 났다
(main 2026-12-12 두 번, PR #244 한 번). 실패한 실행의 로그로 보면 Gateway 는 Redis 를 다시 잡았는데 auth-service 는 아직 다시 잡는 중이었고,
그 사이 access token(CI 45초)이 끝나 Gateway 가 갱신을 부르자 auth-service 가 503 을 냈다. Gateway 의 `RefreshFailureFilter` 는 갱신 실패를
모두 "이 로그인을 더 쓸 수 없음"으로 보고 세션을 끝냈다(`BFF 토큰 갱신 실패(server_error), 세션을 끝내고 401`). `/api/me` 는 Gateway 가 세션만 보고
답해 200 이고, 토큰을 붙여 보내는 `/api/points/me` 에서만 드러났다. 토큰이 끝나는 때와 두 서비스가 다시 잡는 때가 겹칠 때만이라 가끔이었다.
이제 거절(`invalid_grant`·`invalid_token` 등, 다시 해도 같은 답)만 세션을 끝내고 401 이고, 그 밖(`server_error` 등 인증 서버가 잠시 답하지 못함)은
세션과 토큰을 두고 503 + `Retry-After` 로 답해 다음 요청이 같은 refresh token 으로 다시 갱신한다(`GatewayBffTest`, 고치기 전 코드로는 실패).
auth-service 가 늦게 다시 붙은 것은 Lettuce 의 재연결 대기 때문이다: 1ms 부터 두 배씩 최대 30초라(연결 시도마다 2초 타임아웃이 더해진다)
Redis 가 수십 초 멈추면 다음 시도까지 몇 초를 기다린다. 두 서비스 모두 상한을 1초로 두었다(`RedisReconnectConfig`).

**찾아서 고친 것: Redis 이미지를 바꾼 배포 뒤 약 10분 동안 로그인이 안 됐다(2026-12-29, 운영).** `redis:8.12.2` 로 올리는 배포(#380)가
Redis 컨테이너를 새로 만들어 IP 가 바뀌었는데, auth-service 는 옛 주소로 계속 붙으려 해 `/csrf` 가 503 이었다. Lettuce(Netty DNS)는 응답의 TTL 만큼
주소를 기억하고 Docker 내장 DNS 의 TTL 은 600초다. JDK 캐시(`sun.net.inetaddr.ttl=1`)와는 다른 캐시라 이미 줄여 둔 설정이 듣지 않았다.
위의 27a~27d 는 같은 컨테이너를 멈췄다 켜서 IP 가 그대로라 이 경우를 보지 못했다. 로컬에서 IP 를 바꿔 고치기 전 코드가 70초 넘게 503, 고친 코드가 바로 200 인 것을
확인하고, 두 서비스의 캐시를 2초로 줄였다(`RedisReconnectConfig`, `REDIS_DNS_CACHE_MAX_TTL`). 27e 가 CI 에서 본다.

멈춘 동안 쿠키 없이 로그인을 시작하면 Gateway 는 503 과 함께 저장하지 못한 새 세션의 쿠키를 준다. 원래 세션이 없던 요청이라 잃는 것은 없고,
Redis 가 돌아오면 그 쿠키는 없는 세션이라 새로 로그인을 시작한다. 로그인한 쿠키를 가진 요청(API·로그인 시작)은 쿠키를 건드리지 않는다.
