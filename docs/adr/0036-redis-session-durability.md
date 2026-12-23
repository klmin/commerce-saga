# ADR 0036. Redis 를 다시 띄워도 로그인이 남고, 멈춘 동안은 로그아웃이 아니라 "잠시 후 다시"로 답한다

- 상태: 채택 (2026-12-12, 후속 23. 23-3 시나리오 27 로 확인)
- 날짜: 2026-12-11
- 보완: [ADR 0017](0017-auth-sas-gateway-bff-spa.md) 대가 "요청이 SCG 세션(Redis)에 묶인다(Redis 장애면 다시 로그인)",
  [ADR 0008](0008-auth-self-issued-jwt.md) "Redis 를 잃으면 모두 다시 로그인하면 될 뿐 … 영속화(RDB/AOF)를 끈다",
  [인증 재구성 설계](../auth-sas-bff-design.md) 12절 첫 줄

## 배경

로그인 상태는 모두 Redis 하나에 있다. Redis 는 영속화를 끈 단일 인스턴스다(compose `--save "" --appendonly no`, helm Deployment 1개, EC2 도 같은 compose).

| 키 접두어 | 주인 | 내용 | 잃으면 |
|---|---|---|---|
| `gateway:session` | Gateway | BFF 세션(access·refresh token) | API 401 → 로그인 시작 |
| `auth:session` | auth-service | SSO 로그인 세션(기기) | 로그인 화면(아이디·비밀번호 다시) |
| `gateway:bff:oidc:*` | Gateway | 어느 Gateway 세션이 어느 SSO 세션(`sid`)인지 (ADR 0034) | 세션도 같이 사라지므로 할 일 없음 |
| 로그인 실패 횟수 | auth-service | 아이디 + IP·아이디 전체 (ADR 0032) | 잠금이 풀린다 |
| 회전한 refresh token 표시 | auth-service | 옛 토큰 재사용 판별 (ADR 0031, 인가 기록에는 새 토큰만 있다) | 옛 토큰이 와도 재사용으로 알아보지 못하고 그냥 거절(그 로그인을 끊지 않음) |
| 갱신 잠금 | Gateway | 같은 세션의 갱신을 하나로 (ADR 0031) | 잠금 없이 갱신(이미 그렇게 처리) |
| rate limit 버킷 | Gateway | 사용자·IP 별 토큰 버킷 | 버킷이 다시 찬다(Redis 오류면 통과) |

"Redis 를 잃으면 다시 로그인하면 될 뿐 데이터 불일치는 없다"는 판단은 그대로 맞다. 주문·포인트·재고는 Redis 와 상관없다.
문제는 사용자 쪽에서 보이는 두 가지다.

1. **Redis 가 다시 뜨면 모든 사용자가 로그아웃된다.** Redis 가 실제로 고장 나지 않아도 일어난다: 이미지 올리기(인프라 이미지 버전을 고정했으므로
   올릴 때마다), k8s 노드 비우기·Pod 이동, 메모리 한도(128Mi)를 넘은 OOMKill, EC2 재부팅. 가장 흔한 경우이고, 재시작은 몇 초인데 그 대가가
   "전원 재로그인 + 로그인 실패 횟수 초기화"다
2. **Redis 가 멈춘 동안의 응답이 정해져 있지 않다.** Gateway·auth-service 모두 세션 저장소 오류를 따로 처리하지 않아 쿠키가 있는 요청은 기본 오류(5xx)로
   끝난다(23-2 에서 확인: Gateway 는 쿠키가 있는 API·로그인 시작 모두 500, auth-service 도 500). 화면은 그것을 일반 오류로 보여 주고, 401 이 섞이면 로그인을 시작하는데 auth-service 도 SSO 세션을
   만들 수 없어 로그인 화면이 또 실패한다. refresh token 회전도 옛 토큰 표시를 Redis 에 먼저 남기므로(ADR 0031) 갱신도 실패한다

## 검토한 선택지

| 선택지 | 재시작 때 로그인 | 멈춘 동안 | 비용·문제 |
|---|---|---|---|
| A. 지금 그대로(한계로 적어 둠) | 모두 잃음 | 500 | 없음 |
| B. 영속화(AOF) + 디스크 | 남음(최대 1초 손실) | 그대로 | 볼륨 하나. 디스크에 토큰이 남음(아래 5) |
| C. 복제 + Sentinel(또는 Cluster) | 남음 | 몇 초 뒤 자동 전환 | Redis 3대 이상, Sentinel 설정, 로컬·CI·EC2 한 대에 과함 |
| D. 세션을 Postgres 로(Spring Session JDBC) | 남음 | DB 장애와 같아짐 | Gateway 는 WebFlux 라 reactive JDBC 세션 저장소가 없고, Gateway 는 DB 가 없다(ADR 0017) |
| E. 세션을 없앰(토큰을 암호화해 쿠키로) | 남음 | 영향 없음 | 토큰이 브라우저 쿠키 값으로 나간다. AGENTS 인증 규칙·ADR 0017 위반 |

B 는 가장 흔한 경우(1)를 볼륨 하나로 없앤다. C 는 B 위에 얹을 수 있는 다음 단계이고 앱 코드는 바뀌지 않는다(Lettuce 의 Sentinel 설정).
D·E 는 구조를 거스른다. 멈춘 동안(2)은 어느 선택지든 앱이 응답을 정해야 한다.

## 결정

### 1. Redis 를 AOF 로 영속화하고 디스크에 둔다 (B)

- `--appendonly yes --appendfsync everysec`, RDB 스냅샷(`--save`)은 끈다. 다시 뜨면 AOF 를 읽어 세션·실패 횟수가 그대로다. 잃는 것은 마지막 1초 쓰기까지
- 저장 위치
  - 로컬·CI compose(`infra/docker-compose.yml`), EC2(같은 compose): 이름 있는 볼륨 `redis-data`, 컨테이너 메모리 한도 320m·`maxmemory` 256mb. 지우려면 `docker compose down -v`(지금 "Redis 를 지우고 새로 만든다" 안내는 이 명령으로)
  - helm: `Deployment` → `StatefulSet` + `volumeClaimTemplates`(1Gi, 기본 StorageClass). 디스크가 한 노드에 붙으므로(RWO) 같은 Pod 이 다시 붙는다
- 메모리: `--maxmemory` 를 컨테이너 한도보다 낮게(helm 128Mi 한도면 96mb) 두고 정책은 `noeviction`. 세션은 모두 TTL 이 있어 `volatile-*` 정책이면 찼을 때
  아무 세션이나 조용히 지워 사용자가 이유 없이 로그아웃된다. `noeviction` 이면 쓰기가 실패하고 그것은 아래 2 의 "멈춘 동안"과 같게 처리되어 드러난다.
  한도를 넘겨 OOMKill 되는 일(지금은 데이터를 모두 잃는다)도 막는다
- 마지막 1초를 잃는 경우: 그 1초 안에 회전한 refresh token 이 Gateway 세션에 저장되지 않았으면, 다음 갱신이 옛 토큰을 보낸다. 인가 기록(Postgres)에는
  새 토큰만 있으므로 갱신은 거절된다(옛 토큰 표시가 남아 있으면 재사용으로 보고 그 로그인을 끊는다, ADR 0031). Gateway 는 세션을 끝내고 401 이고, 그
  사용자 하나가 다시 로그인한다(SSO 세션이 남아 있으면 화면 없이). `appendfsync always` 는 요청마다
  세션을 쓰므로(마지막 접근 시각) 디스크 쓰기가 요청 수만큼 늘어 쓰지 않는다

### 2. Redis 가 멈춘 동안은 503 으로 답하고 세션을 끝내지 않는다

- Gateway: 세션 저장소(읽기·쓰기)가 Redis 오류(연결 실패·타임아웃 2초·`noeviction` 쓰기 거절)면 `/api/**` 는 **503 + `Retry-After: 5` + Problem Details**
  (`type` 에 세션 저장소를 쓸 수 없음을 나타내는 값). 401 로 바꾸지 않고 세션을 무효화하지 않는다. 쿠키가 그대로이므로 Redis 가 돌아오면(1 로 데이터가
  남아 있으므로) 다음 요청이 그대로 이어진다. 화면 경로(`/oauth2/authorization/*`·`/login/oauth2/code/*`·`/logout`)도 같은 503
- 세션 쿠키가 없는 요청(비로그인 상품 목록·검색)은 Redis 를 읽지 않으므로 지금처럼 통과한다. rate limit 은 지금처럼 Redis 오류면 통과(fail-open)
- auth-service: SSO 세션·로그인 실패 횟수를 읽고 쓰지 못하면 로그인(`POST /login`)·`/oauth2/authorize`·기기 API 는 **503**. 로그인 잠금을 확인할 수 없을 때
  로그인을 통과시키지 않는다(fail-closed: 잠금을 우회하는 길이 되지 않게). 토큰 갱신(`/oauth2/token`)은 옛 토큰 표시를 남기지 못하면 회전하지 않고
  실패하는 지금 처리(ADR 0031)를 그대로 둔다. Gateway 도 세션을 읽지 못해 갱신까지 가지 않는다
- 화면(`packages/bff`): 503 이면 로그인을 시작하지 않고 "잠시 후 다시 시도해 주세요"를 보여 준다. GET 은 TanStack Query 재시도에 맡기고, 상태를 바꾸는
  요청은 자동으로 다시 보내지 않는다(사용자가 다시 누른다). 인증 화면도 503 이면 같은 안내
- 지표·경보: Gateway·auth-service 에서 Redis 오류로 503 을 낸 수 `…_session_store_unavailable_total`, 이것이 1분 넘게 늘면 경보 `SessionStoreUnavailable`.
  Redis 자체 지표(exporter)는 두지 않는다

### 3. 복제·자동 전환(C)은 하지 않는다

단일 Redis + 영속화로 재시작은 몇 초이고 그동안은 2 의 503 이다. 노드 장애로 디스크째 잃으면 지금처럼 모두 다시 로그인한다.
운영 환경이라면 관리형(ElastiCache Multi-AZ 등)이나 Sentinel 로 바꾸는 것이 다음 단계이고, 앱은 `spring.data.redis.sentinel.*` 설정만 바뀐다.

### 4. 데이터 정합성 판단은 바꾸지 않는다

Redis 는 여전히 "잃어도 다시 로그인하면 되는" 저장소다. 주문·포인트·재고 같은 상태를 Redis 에 두지 않는다는 원칙, 갱신 잠금이 실패하면 잠금 없이
갱신한다는 처리(ADR 0031), rate limit fail-open 은 그대로다. 이 ADR 은 사용자가 겪는 재로그인을 줄일 뿐이다.

### 5. 디스크에 남는 토큰

AOF 에는 BFF 세션 안의 access·refresh token 이 평문으로 남는다. 같은 토큰은 이미 auth DB `oauth2_authorization` 에 있으므로 새로 생기는 노출 경로는
"Redis 볼륨"이다. 볼륨은 Redis 컨테이너만 붙이고, compose 는 Redis 포트를 로컬에만(EC2 는 compose 네트워크 밖으로 열지 않음), k8s 는 PVC 를 그
StatefulSet 만 쓴다. EC2 는 Docker 볼륨이 루트 EBS 에 있고 그 디스크는 암호화돼 있다(`deploy/ec2/terraform/compute.tf` `encrypted = true`, 23-1 에서 확인).

## 진행

| 단계 | 내용 |
|---|---|
| 23-0 | 이 ADR, 설계 문서 12절·PROGRESS 연결 |
| 23-1 | 영속화: compose·EC2 볼륨, helm StatefulSet + PVC, `maxmemory`·`noeviction`. compose CI·k8s kind CI 에서 Redis 재시작 뒤 로그인 유지 확인 |
| 23-2 | 멈춘 동안 503: Gateway 세션 저장소 오류 → 503, auth-service 로그인·authorize·기기 API 503(잠금 fail-closed), 화면 안내, 지표·경보 |
| 23-3 | 시나리오 27: (a) Redis 재시작 뒤 `/api/me` 200 그대로 (b) 멈춘 동안 로그인 사용자 `/api/me` 503·쿠키 그대로, 비로그인 검색 200 (c) 복구 뒤 같은 쿠키로 200 (d) 멈춘 동안 로그인 시도 503, 잠금 횟수가 재시작 뒤에도 남음 |

### 23-3 구현 메모

- [시나리오 27](../scenarios/27-redis-outage.md) `scripts/smoke-redis-outage.sh` 가 실제 Redis 를 멈추고 되살리며 (a)~(d)를 본다. compose CI(호스트 방식)에서 돈다.
  k8s kind CI 는 23-1 그대로 Redis Pod 를 지운 뒤 세션 유지(a)만 본다
- 실제로 멈춰 보니 auth-service 의 503 이 2~3분 뒤에 나갔다: Redis 명령 타임아웃이 Lettuce 기본값(60초)이고 로그인·CSRF 요청이 Redis 를 두세 번 부른다.
  Gateway 와 같게 `spring.data.redis.timeout`·`connect-timeout` 2초로 둔다. 23-2 통합 테스트는 아무도 듣지 않는 포트(연결 즉시 거절)라 이 경우를 보지 못했다.
  시나리오는 503 을 15초 안에 받지 못하면 실패한다

### 23-2 구현 메모

- "Redis 를 쓸 수 없음"의 판단(두 서비스에 같은 `RedisUnavailable`): 연결 실패·끊김·명령 시간 초과, 그리고 Redis 가 명령을 거절한 응답 중 일시 상태인
  `OOM`(noeviction)·`LOADING`(다시 뜨며 AOF 를 읽는 중)·`MISCONF`·`READONLY`·`MASTERDOWN`·`BUSY`. 그 밖의 명령 오류(`WRONGTYPE` 등)는 코드 문제라 500 그대로
- Gateway: 오류 처리기(`SessionStoreUnavailableHandler`, Boot 처리기보다 앞)가 503 을 쓴다. 세션은 응답을 내보낼 때 저장되는데, 본문 없이 끝나는
  응답(로그인 시작의 리다이렉트)은 Spring 이 오류 처리기를 다 지난 뒤에 내보내 저장 실패가 500 으로 새어 나갔다. 필터 체인 안에서 먼저 내보내게
  해(`CommitResponseFilter`) 그 실패도 503 이 된다
- auth-service: Spring Session 필터보다 바깥 필터(`SessionStoreUnavailable`)가 잡고, 컨트롤러 안의 오류(기기 API)는 `GlobalExceptionHandler` 가 같은 응답을 쓴다
- 본문: fetch(`Accept: application/json`)면 Problem Details(`type` = `urn:commerce-saga:problem:session-store-unavailable`), 브라우저가 화면으로 연
  주소(`Accept: text/html`: 로그인 시작·콜백, 로그인 폼 제출)면 짧은 안내 HTML. 둘 다 `Retry-After: 5`·`Cache-Control: no-store`, 쿠키를 지우지 않는다
- 화면: `packages/bff` 는 이 `type` 의 503 이면 로그인을 시작하지 않고 문구를 보여 주며, 조회는 5초 간격으로 세 번까지 다시 한다(다른 5xx 는 지금처럼 한 번).
  인증 화면은 CSRF·기기 API 가 이 503 이면 "잠시 후 다시"를 보여 준다
- Gateway 가 토큰을 갱신하다 auth-service 가 503(그쪽 Redis 를 다시 잡는 중) 등으로 잠시 답하지 못하면, 세션을 끝내지 않고 같은 503 으로 답한다.
  세션을 끝내고 401 로 답하는 것은 거절(`invalid_grant`·`invalid_token` 등)뿐이다(`RefreshFailureFilter`, 시나리오 27 "되살린 직후 가끔 로그아웃")
- Redis 가 돌아오면 Gateway·auth-service 모두 1초 안에 다시 붙는다(`RedisReconnectConfig`, `REDIS_RECONNECT_MAX_DELAY`). Lettuce 기본은 1ms 부터
  두 배씩 최대 30초를 기다려, Redis 가 수십 초 멈추면 돌아와도 한쪽이 몇 초~30초 더 503 이었다(시나리오 27)
- Redis 가 멀쩡해도 Gateway 가 드물게 2초 멈췄다가 503 을 냈다. Lettuce 가 나눠 온 응답을 읽다 소켓 읽기를 끈 채로 두는 경쟁
  ([redis/lettuce#3982](https://github.com/redis/lettuce/issues/3982), 7.9.0 에도 있음)이라, 읽기를 마칠 때마다 다시 켠다(`RedisAutoReadConfig`).
  리액티브 명령에만 있어 auth-service(서블릿)는 해당하지 않는다. Lettuce 가 고치면 지운다
- 지표 `gateway_session_store_unavailable_total`·`auth_session_store_unavailable_total`, 경보 `SessionStoreUnavailable`(1분 동안 늘고 1분 더 이어지면, critical)

## 결과

- 좋아지는 것: Redis 재시작(이미지 올리기·Pod 이동·재부팅)에도 사용자가 로그아웃되지 않고, 로그인 잠금도 풀리지 않는다. 멈춘 동안 화면이 로그인 루프에
  빠지지 않고 "잠시 후 다시"를 보여 준다
- 대가: Redis 에 디스크(볼륨·PVC)가 생겨 Redis 가 상태를 가진 구성요소가 된다(k8s 는 StatefulSet). 디스크에 토큰이 남는다(5). 재시작 때 마지막 1초를
  잃으면 드물게 한 사용자가 다시 로그인한다. 메모리가 차면 로그인 사용자 요청이 503 이 된다(조용한 로그아웃 대신 드러나는 장애)
- 남는 한계: Redis 가 멈춘 동안 로그인 사용자는 API 를 쓸 수 없다(503). 디스크째 잃으면 지금처럼 모두 다시 로그인한다
