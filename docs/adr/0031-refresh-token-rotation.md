# ADR 0031. refresh token 회전: SAS 가 갱신마다 바꾸고 옛 토큰이 오면 그 로그인을 끊는다, Gateway 는 세션마다 갱신을 하나로 묶는다

- 상태: 채택 (2026-12-08, 후속 19, 시나리오 25)
- 날짜: 2026-12-08
- 보완: [ADR 0017](0017-auth-sas-gateway-bff-spa.md) 결정 3(5-2 에서 끈 회전을 다시 켠다), [인증 재구성 설계](../auth-sas-bff-design.md) 5절

## 배경

후속 5-2 에서 refresh token 회전을 껐다(`reuseRefreshTokens=true`). 이유는 둘이었다.

1. refresh token 은 브라우저에 나가지 않고 Gateway 세션(Redis)에만 있어 회전으로 탐지할 것이 없다
2. 회전하면 같은 BFF 세션의 API 여럿이 토큰이 끝날 때 같은 refresh token 으로 동시에 갱신하고, 먼저 간 하나만 성공한다.
   늦은 쪽은 `invalid_grant` 라 Gateway 가 세션을 끝내 사용자가 로그아웃된다. Gateway 가 여러 대라 프로세스 안 잠금으로는 막을 수 없다

1 은 "새는 곳이 없다"는 가정이다. Redis 덤프·백업, 세션 저장소 접근 권한, Gateway 의 힙 덤프·로그 실수로 refresh token 이 새면
회전하지 않는 토큰은 로그인부터 14일 동안 그대로 쓰이고, 누가 쓰는지 알 수도 없다. 회전과 재사용 감지는 새어 나간 토큰의
쓸모를 "다음 갱신까지"로 줄이고, 쓰이면 드러나게 한다. 남은 문제는 2 다.

## 결정

### 1. auth-service(SAS): 갱신마다 새 refresh token, 옛 토큰이 오면 그 로그인을 끊는다

- `reuseRefreshTokens=false`. SAS 가 갱신마다 인가 기록의 refresh token 을 새것으로 바꾼다(옛 값은 더 찾을 수 없어 `invalid_grant`)
- 인가 기록 저장소를 감싼 데코레이터(`RefreshTokenReuseDetectingAuthorizationService`)가
  - 저장 때 refresh token 이 바뀌었으면 **옛 토큰의 SHA-256 해시 → 인가 기록 id** 를 Redis(`auth:rt-rotated:<hash>`)에 옛 토큰의
    남은 수명만큼 둔다. 원문은 두지 않는다
  - SAS 가 refresh token 으로 인가 기록을 찾지 못했을 때 그것이 기억한 옛 토큰이면 **그 인가 기록을 지운다**. 정상 클라이언트
    (Gateway)는 늘 최신 토큰만 쓰므로, 옛 토큰이 왔다는 것은 누군가 새어 나간 토큰을 썼다는 뜻이다. 인가 기록에는 최신 refresh
    token 도 있어 공격자와 사용자 모두 더 갱신할 수 없다(사용자는 다음 API 에서 401 → 다시 로그인). 응답은 SAS 그대로
    `invalid_grant`. 경고 로그(인가 기록 id 만)와 `auth_refresh_token_reuse_total`
  - 새 refresh token 의 만료를 바뀌기 전 토큰의 만료보다 늦추지 않는다. SAS 는 새 토큰에 `refresh-token-ttl`(14일)을 새로
    주지만, 그러면 쓰는 동안 끝없이 늘어난다. **로그인부터 14일이 절대 상한**인 지금 수명을 그대로 지킨다
- 감지 범위는 한 로그인(인가 기록 하나 = Gateway 세션 하나)이다. 같은 기기의 다른 화면(SSO 로 받은 다른 인가 기록)·다른 기기는
  그대로다

### 2. Gateway: 같은 세션의 갱신을 Redis 잠금으로 하나로 묶는다

`SingleFlightAuthorizedClientManager` 가 Spring Security 의 인가된 클라이언트 관리자를 감싼다.

1. 세션의 access token 이 아직 쓸 만하면(만료 60초 전까지) 그대로 쓴다. 대부분의 요청은 Redis 를 더 부르지 않는다
2. 갱신이 필요하면 `gateway:bff:refresh-lock:<세션 id>:<클라이언트>` 를 `SET NX PX`(10초)로 잡는다. 잡은 요청은
   **저장소의 세션을 다시 읽어**(요청이 처음 읽은 세션 사본에는 그 뒤에 저장된 토큰이 없다) 그새 다른 요청이 갱신했으면 그 토큰을
   쓰고, 아니면 갱신한 뒤 **세션을 바로 저장하고** 잠금을 푼다(제 값일 때만 지우는 Lua)
3. 잠금을 못 잡은 요청은 100ms 마다 저장소의 세션을 다시 읽어 토큰이 바뀌면 그것을 쓴다(제 세션에도 저장). 바뀌었는지는
   만료가 아니라 토큰 값으로 본다(새 토큰도 수명이 60초보다 짧으면 "곧 끝남"이다)
4. 10초를 기다려도 바뀌지 않거나, 클라이언트가 사라졌거나(앞 요청의 갱신이 거절돼 지워짐), Redis 잠금이 안 되면 예전처럼 직접
   갱신한다. 거절되면 지금처럼 세션을 끝내고 401

메트릭 `gateway_bff_token_refresh_total{result}`: `refreshed`(잠금을 잡고 갱신), `reused`(다른 요청이 갱신한 토큰을 씀),
`wait_timeout`, `lock_unavailable`. 설정 `gateway.bff.refresh.*`(`clock-skew`·`lock-ttl`·`wait-timeout`·`poll-interval`).

## 고려한 안

| 안 | 버린 이유 |
|---|---|
| 지금처럼 회전하지 않는다 | 새어 나간 refresh token 이 14일 동안 조용히 쓰인다. 세션 저장소가 새는 경우를 막을 수 없다 |
| 회전하되 SAS 에 짧은 유예(직전 토큰을 몇 초 받아 줌, ADR 0008 방식) | SAS 가 유예를 지원하지 않아 토큰 발급 흐름을 직접 고쳐야 한다. 유예 안의 옛 토큰은 새 토큰을 받을 수 없어(원문을 두지 않음) 늦은 요청은 결국 실패한다. 동시 갱신 자체를 없애는 편이 간단하다 |
| Gateway 프로세스 안 잠금(single-flight) | Gateway 가 여러 대라 같은 세션의 요청이 다른 인스턴스로 가면 막지 못한다 |
| 토큰을 세션이 아닌 별도 Redis 키에 두고(세션 id 로) 늘 그곳에서 읽는다 | 로그인·로그아웃·SSO 로그아웃이 Spring Security 의 세션 저장소를 쓰므로 저장소를 바꾸면 여러 곳이 바뀐다. 갱신이 필요할 때만 세션을 다시 읽는 편이 바뀌는 곳이 적다 |
| 재사용이면 그 사용자의 모든 로그인을 끊는다 | 탈취된 것은 한 세션의 토큰이다. 다른 기기까지 끊을 근거가 없다(필요하면 "다른 기기 모두 로그아웃", ADR 0017 5-6) |

## 결과

- 좋아진 것: 새어 나간 refresh token 은 다음 갱신(최대 15분 = access token 수명) 뒤엔 쓸 수 없고, 쓰이면 그 로그인이 끊기며 로그·메트릭에
  드러난다. 같은 세션의 동시 API 는 갱신 한 번으로 모두 통과한다(`GatewayBffTest`, CI `compose` 의 스모크는 access token 을 45초로 둬
  매 요청이 회전을 거친다)
- 남는 것
  - 공격자가 사용자보다 먼저 갱신하면 사용자가 다음 갱신 때 옛 토큰을 내는 쪽이 되어, 그때 로그인이 끊긴다(공격자도 같이). 그 사이
    (최대 한 번의 access token 수명) 공격자는 API 를 쓸 수 있다
  - 끊긴 로그인의 이미 나간 access token 은 끝날 때까지(최대 15분) 유효하다(ADR 0008 의 한계 그대로)
  - Gateway 잠금을 넘어 같은 refresh token 이 SAS 에 동시에 두 번 가면(Redis 장애·10초 넘는 갱신) SAS 는 둘 다 회전할 수 있고,
    늦게 저장한 쪽이 이겨 다른 쪽이 받은 토큰은 다음 갱신 때 재사용으로 걸린다(그 로그인이 끊겨 다시 로그인)
- 배포 순서: Gateway(잠금)를 먼저, auth-service(회전)를 뒤에 올린다. 거꾸로면 잠금 없는 Gateway 의 동시 갱신이 재사용으로 걸려 그때
  로그인한 사용자가 한 번 다시 로그인한다(데이터 문제는 없다)
- 비용: 갱신 때만 Redis 명령 몇 개(잠금·세션 다시 읽기·저장·풀기), 회전마다 Redis 키 하나(옛 토큰 남은 수명만큼)와 인가 기록 읽기 하나
