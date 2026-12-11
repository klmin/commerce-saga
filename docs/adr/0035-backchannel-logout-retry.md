# ADR 0035. 전달에 실패한 Back-Channel Logout 을 access token 수명 안에서 다시 보낸다

- 상태: 채택 (2026-12-11, 후속 22)
- 날짜: 2026-12-11
- 보완: [ADR 0034](0034-backchannel-logout.md) 1 "실패해도 로그아웃은 성공이다", "남는 한계: Back-Channel 전달이 실패하면 예전처럼 최대 15분"

## 배경

ADR 0034 에서 auth-service 는 기기를 로그아웃할 때 Gateway 에 logout token 을 **한 번** 보낸다(연결 1초·응답 2초). 그 순간 Gateway 가
배포·재시작·잠깐의 네트워크 문제로 받지 못하면 알림은 사라진다. 그러면 그 기기의 Gateway 세션은 access token 이 끝날 때까지(최대 15분)
API 를 계속 부른다. 롤링 배포는 늘 하므로(EC2 롤링, k8s) 드문 일이 아니다.

다시 보낼 가치가 있는 기간은 정해져 있다. 로그아웃 때 refresh token 을 이미 지웠으므로, 로그아웃 + access token 수명(15분)이 지나면 그
Gateway 세션은 갱신이 거절되어 저절로 끝난다. 그 뒤에 보내는 알림은 할 일이 없다.

## 결정

### 1. 처음에는 지금처럼 바로 보내고, 실패한 클라이언트만 DB 목록에 남긴다

- 로그아웃 요청 안에서 클라이언트(`gateway-web`·`gateway-admin`)마다 한 번 보낸다(지연은 지금과 같다). 실패해도 로그아웃은 성공이다
- 2xx 를 받지 못한 클라이언트마다 `backchannel_logout_retry`(auth DB, V5) 에 한 행: `client_id`·`user_id`·`sid`·`attempts`·
  `next_attempt_at`(지금 + 2초)·`deadline`(지금 + `auth.oauth.access-token-ttl`)
- 다시 보낼 때마다 logout token 을 새로 만든다(새 `jti`, `iat` = 보내는 때, `exp` 2분). Gateway 는 이미 지운 세션에 다시 와도 0개를
  지우고 200 이므로 여러 번 닿아도 안전하다

### 2. 스케줄러가 간격을 늘려 가며 deadline 까지 보낸다

- 1초마다(`auth.oauth.backchannel-logout.retry.interval`) `next_attempt_at` 이 지난 행을 오래된 순으로 **한 행씩** 집어 보낸다(한 주기에 50개까지)
- 집기는 한 문장이다: `update … set attempts = attempts + 1, next_attempt_at = 지금 + lease(30초) where id = (select … limit 1 for update skip locked) returning …`.
  한 행씩 집으므로 lease 는 그 행 하나를 보내는 동안(연결 1초 + 응답 2초)만 버티면 된다. 여러 인스턴스가 함께 돌아도 같은 행을 같이 보내지 않고,
  보내다 죽으면 lease 뒤에 다른 인스턴스가 다시 집는다
- 미루기·지우기는 집을 때의 `attempts` 가 그대로일 때만 한다(`where id = ? and attempts = ?`). lease 가 지나 다른 인스턴스가 다시 집은 행은
  늦게 끝난 앞 작업자가 덮어쓰지 못한다
- 보내기는 트랜잭션 밖에서 한다. 받으면 행을 지우고, 실패하면 `next_attempt_at` = 지금 + 2초 × 2^attempts(최대 60초). 4·8·16·32·60·60…초로,
  15분 동안 20번 남짓
- `deadline` 이 지난 행은 보내지 않고 지운다(지표 `result=expired`, WARN 로그)

### 3. `sid` 없는 알림(그 사용자의 모든 로그인)은 다시 보내지 않는다

기기 id 없는 예전 세션의 OIDC 로그아웃은 `sid` 없이 `sub` 만 보낸다(그 사용자의 Gateway 세션 모두). 이것이 늦게 닿으면 로그아웃 **뒤에**
사용자가 새로 한 로그인까지 끝낸다. `sid` 알림은 지운 SSO 세션의 것이라 그 뒤의 로그인(새 SSO 세션 = 새 `sid`)과 겹치지 않는다.
`sub` 알림은 예전 세션에서만 생기고 드물어 한 번만 보낸다(`result=not_retried`).

### 4. 지표

- 보낼 때마다: `auth_backchannel_logout_total{client,result=ok|failed}` (ADR 0034 그대로, 다시 보낸 것도 센다)
- 다시 보내기: `auth_backchannel_logout_retry_total{client,result=queued|queue_failed|delivered|expired|not_retried}`
- 목록에 남기기가 실패해도(DB 장애) 예외를 던지지 않는다(`queue_failed`, WARN 로그). 로그아웃은 이미 끝났고, 뒤의 처리(다른 클라이언트 알림,
  OIDC 로그아웃의 SSO 세션 무효화)가 이어져야 한다. 그 알림만 예전처럼 최대 15분

## 고른 이유 (다른 방법)

| 방법 | 안 고른 이유 |
|---|---|
| 요청 안에서 몇 번 더 보낸다 | 재시작 동안(수십 초)을 넘기지 못하고, 로그아웃 응답이 그만큼 늦는다 |
| 로그아웃 상태 변경과 알림 기록을 한 트랜잭션에(outbox 처럼) | 로그아웃은 DB(인가 기록)·Redis(SSO 세션·기기 기록)를 함께 지워 원래 한 트랜잭션이 아니다(ADR 0034, `DeviceService`). 보내기 전에 죽으면 알림은 사라지지만, 그때도 refresh token 은 이미 지워져 15분 상한은 남는다. 드문 경우를 위해 모든 로그아웃에 쓰기를 더하지 않는다 |
| Redis 에 목록(정렬 집합) | 여러 인스턴스가 나눠 집으려면 Lua 스크립트가 필요하다. Postgres `FOR UPDATE SKIP LOCKED` 는 outbox relay 와 같은 방법이라 익숙하다 |
| Kafka(`auth.events`)로 Gateway 에 알린다 | ADR 0034 에서 고르지 않은 이유 그대로(Gateway 는 RP, 표준 프로토콜이 있다) |
| 4xx 는 다시 보내지 않는다 | Gateway 가 토큰을 거절하는 경우(키·설정이 어긋남)도 15분 안에서 끝나고, 배포 중 잠깐의 404 와 가르기 어렵다. 모두 같은 규칙으로 다시 보낸다 |

## 결과

- Gateway 가 잠깐 멈춰 있던 동안 로그아웃한 기기도, Gateway 가 돌아오면 몇 초 안에(최대 60초 간격) Gateway 세션이 끝난다
- auth DB 에 표 하나(실패했을 때만 행이 생기고 성공·만료면 지운다). 1초마다 인덱스로 조회 하나(인스턴스마다)
- 남는 한계
  - 로그아웃을 처리하다 알림 행을 쓰기 전에 auth-service 가 죽으면 그 알림은 사라진다(최대 15분, ADR 0034 그대로)
  - `sid` 없는 예전 세션 로그아웃은 한 번만 보낸다(3)
  - Gateway 가 15분 넘게 멈추면 다시 보내기를 그만두지만, 그때는 갱신이 거절되어 세션이 이미 끝났다
