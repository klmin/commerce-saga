# 시나리오 13. 가입 → 포인트 계정 (auth.events 코레오그래피)

새로 가입한 사용자에게 포인트 계정이 생기고(가입 축하 1,000P), 그 포인트로 주문할 수 있는지 확인한다. 전에는 포인트 시드(user1~user4)만 계정이 있어서 가입한 사용자가 포인트를 쓰는 주문은 포인트 단계에서 실패하고 보상으로 끝났다.

서비스 사이 직접 호출 없이 이벤트로 잇는다. auth-service는 누가 듣는지 모르고 "가입했다"는 사실만 알린다.

## 흐름

```
POST /auth/signup
  auth-service: users INSERT + outbox(UserRegistered, auth.events, 키 = userId)   ← 한 트랜잭션
  relay(스케줄러 또는 Debezium auth-outbox 커넥터) → auth.events
point-service AuthEventsListener
  processed_message INSERT (같은 메시지 재전달이면 건너뜀)
  point_accounts INSERT … on conflict (user_id) do nothing (잔액 = 가입 축하 포인트)   ← 한 트랜잭션
```

| 항목 | 결정 |
|---|---|
| 메시지 | `UserRegistered(userId, registeredAt)`, 토픽 `auth.events`(auth-service 소유), 키 `userId`(UUID 문자열). `userId` 는 auth-service 가 가입 때 만드는 UUIDv7 (ADR 0018). 아이디·비밀번호 같은 개인정보는 싣지 않는다 |
| 원자성 | 사용자 저장과 outbox INSERT가 같은 `@Transactional`. 가입이 롤백(아이디 중복 등)되면 이벤트도 없다 |
| 멱등 | 같은 메시지 재전달은 `processed_message`, 내용이 같은 다른 메시지는 `point_accounts` PK(`user_id`)로 거른다. 몇 번 와도 계정 하나, 축하 포인트 한 번. 이미 쓴 잔액을 되돌리지 않는다 |
| 이미 있는 계정 | 시드 사용자(user1~user4) 등 계정이 있으면 그대로 둔다 |
| 오류 | 이벤트 토픽이라 관심 없는 타입은 건너뛴다. `type` 헤더가 없거나 본문·`id` 헤더·`userId`가 이상하면 `auth.events.DLT` |
| 가입 축하 포인트 | `point.account.signup-bonus`(`POINT_SIGNUP_BONUS`, 기본 1,000) |
| relay | 다른 서비스와 같다. 스케줄러(기본) 또는 Debezium `infra/connect/auth-outbox.json`(slot `auth_outbox_slot`, `auth_svc`에 replication 권한) |
| 계정이 생기기 전 주문 | 가입 직후 아주 짧은 사이에 포인트를 쓰는 주문이 오면 지금처럼 포인트 단계 실패 → 역순 보상 → `CANCELLED` (주문 Saga는 바꾸지 않음) |

## 재현

1. 인프라, 다섯 서비스, auth-service, gateway를 띄운다 (Debezium 모드면 `scripts/register-connectors.sh`가 `auth-outbox`도 등록)
2. `scripts/smoke-signup-points.sh`

CI `e2e`가 두 relay 모드에서 시나리오 10 다음에 돈다. 시나리오 9의 가입(smoke-auth)도 같은 흐름으로 계정을 만든다. 시나리오 3(오프셋 되감기)은 point-service 그룹의 `auth.events`도 처음으로 되감아, 이미 처리한 `UserRegistered`가 다시 와도 포인트가 바뀌지 않는지 함께 본다. 이때 메시지가 한 번도 없던 `auth.events` 파티션은 커밋 오프셋이 없어 lag가 `-`로 나오므로 따라잡은 것으로 본다(첫 CI 실행에서 이 때문에 시나리오 3이 실패해 고쳤다).

## 기대 결과

| 단계 | 기대 |
|---|---|
| 13a | 새로 가입한 사용자(토큰 `sub` = auth-service 가 만든 UUIDv7) `GET /api/points/me` → 몇 초 안에 404에서 200, 잔액 1,000P |
| 13b | 그 사용자가 300P를 써서 주문 → `COMPLETED`, 잔액 700P |
| 13c | `point_accounts`에 그 사용자 행 1개, 시드 계정 user1~user4(고정 UUID, `scripts/lib/users.sh`) 그대로 |
| 13d (F-2a) | `GET /api/points/me/history` → 최신순으로 주문 사용(−300P, `USED`), 가입 축하 지급(+1,000P, `SIGNUP_BONUS`). `point_grants`에 그 사용자 행 1개 |
| 13e ([ADR 0057](../adr/0057-signup-coupon.md)) | `GET /api/coupons/mine` → 신규가입 쿠폰 한 장(`ISSUED`). 받을 수 있는 쿠폰 목록에는 없고, 기존 회원이 직접 받으면 404 |

테스트로도 확인한다: `AuthServiceTest`(가입 성공 때만 이벤트 1번), `AuthIntegrationTest`(가입하면 outbox에 `auth.events`/`UserRegistered` 1행, 중복 가입은 409이고 행 없음), `PointAccountServiceTest`(재전달·중복·시드 계정·잔액 보존), `AuthEventsListenerTest`(타입 분기, DLT 대상), `PointIntegrationTest`(Kafka로 같은 이벤트 재전달·중복 → 계정 1개·1,000P, 포인트를 쓴 뒤 늦게 온 같은 이벤트가 잔액을 되돌리지 않음).

## 실제 결과

CI `e2e` 실행 로그 ([PR #34 첫 실행, 2026-11-23](https://github.com/klmin/commerce-saga/actions/runs/45192845056), GitHub Actions ubuntu-latest). scheduler 모드(debezium 모드도 같은 결과로 PASS, 계정 확인까지 94ms):

```
== 13a. 가입하면 포인트 계정이 생긴다
  ok  가입 signup_1795443745_28419 → userId 1001
  ok  포인트 계정 생성 53ms 안에 확인, 잔액 1000P (가입 축하)
== 13b. 그 포인트로 주문
  ok  주문 …b9a1485e COMPLETED, 잔액 1000 → 700P
== 13c. 계정은 하나
  ok  point_accounts 사용자 1001 행 1개
  ok  시드 계정(1~4) 그대로
PASS: 시나리오 13 (가입 → 포인트 계정)
```

가입부터 계정 확인까지 scheduler 53ms, Debezium 94ms (그때는 사용자 id 가 숫자였다. 후속 6-2 부터 userId 는 UUIDv7 이고 시드는 고정 UUID, ADR 0018). 이 실행은 시나리오 3(오프셋 되감기)이 메시지가 없던 `auth.events` 파티션 때문에 실패했고, 고친 뒤 재실행([run 45194339865](https://github.com/klmin/commerce-saga/actions/runs/45194339865))에서 시나리오 3·13 모두 두 모드 통과.

Next 화면으로도 확인했다(F-1, 로컬): 회원가입 → 바로 로그인 → "포인트 계정을 만드는 중" → 새로고침하면 1,000P (`frontend/e2e/auth.spec.ts`).

13d는 F-2a에서 더했다. 로컬(Debezium 모드, 서비스 7개 + 커넥터 5개):

```
== 13d. 포인트 내역 = 주문 사용 + 가입 축하 지급 한 번 (F-2a)
  ok  내역: 주문 −300P(USED) → 가입 축하 +1000P, 지급 기록 1개
PASS: 시나리오 13 (가입 → 포인트 계정)
```

## 한계

- ~~가입 축하 포인트 지급은 사용 기록(`point_usages`)에 남지 않는다~~ → F-2a에서 계정을 만드는 트랜잭션에 지급 기록(`point_grants`)을 함께 남긴다. F-2a 전에 가입해 이미 계정이 있는 사용자는 지급 기록이 없다(로컬·CI 데이터만 해당)
- 회원 탈퇴·정지 이벤트는 아직 없다
