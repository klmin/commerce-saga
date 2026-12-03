# 시나리오 23. 재입고 알림: 신청 → 관리자 입고 → inventory.events → notification 이 한 번 알림

품절 상품에 재입고 알림을 신청하면, 관리자가 입고해 inventory 가 "살 수 있음" 전환을 `inventory.events` 로 낼 때 notification-service 가 받아 신청자에게 알림을 한 번 남긴다([ADR 0026](../adr/0026-restock-notification.md)). 같은 이벤트를 search(품절 표시, 시나리오 22)도 받는다. 발행자 inventory 는 누가 받는지 모른다(코레오그래피).

## 구성

| | |
|---|---|
| 신청 | notification `restock_subscriptions`. 사용자·상품마다 ACTIVE 하나(다시 신청하면 그것, 200), 사용자당 100개. 이미 살 수 있으면 409 `ALREADY_IN_STOCK`. API `POST·DELETE /api/notifications/restock-subscriptions`, `GET …/me` |
| 알림 | `inventory.events` 의 `StockAvailabilityChanged`. 상품별 읽기 모델 `product_availability(in_stock, version)` 보다 version 이 클 때만 반영(멱등). 살 수 있음이면 같은 트랜잭션에서 ACTIVE 신청을 NOTIFIED 로 + 신청마다 알림 `RestockAvailable`(신청 id 유니크) |
| 경쟁 | 신청과 알림 처리는 상품 행 `FOR UPDATE` 로 줄 선다. 알림 처리 중 들어온 신청은 기다렸다가 살 수 있음을 보고 409 |
| 화면 | 상품 상세(품절이면 "재입고 알림 신청"·"신청됨 · 신청 취소"), 알림 화면(재입고 알림은 상품 이름·상세 링크, 내 신청 목록·취소) |
| 영구 오류 | `type` 헤더 없음·키와 productId 다름·version < 1·빈 본문은 `inventory.events.DLT`. 관심 없는 타입은 건너뜀 |

## 재현

```bash
docker compose -f infra/docker-compose.yml up -d --wait
# inventory·notification-service, gateway 기동 뒤
bash scripts/smoke-restock-notification.sh
```

k8s(kind): `KAFKA_EXEC="kubectl -n commerce exec -i commerce-dual-role-0 --" KAFKA_BOOTSTRAP=localhost:9092 bash scripts/smoke-restock-notification.sh`

## 확인하는 것 (`scripts/smoke-restock-notification.sh`, CI e2e 두 relay 모드·k8s kind)

| | 기대 |
|---|---|
| 23a 신청 | 재고 0 인 시드 5(모니터암)에 신청하면 201, 다시 신청하면 200(멱등), 내 신청 목록에 있다 |
| 23b 입고 → 알림 | 관리자가 3개 입고하면 몇 초 안에 재입고 알림이 한 번 생기고(productId = 모니터암), 신청은 목록에서 빠진다 (걸린 초를 출력) |
| 23c 살 수 있는 동안 | 신청하면 409 |
| 23d 다시 품절 + 옛 이벤트 | 0 까지 차감하면 새로 신청할 수 있다(201). 그 신청이 ACTIVE 인 상태에서 토픽에 version 1, `inStock=true` 인 옛 이벤트를 넣어도 알림이 생기지 않고 신청도 그대로다(version 비교가 빠지면 여기서 잡힌다) |
| 23e 취소 | 취소하면(204) 목록에서 빠진다 |

자동 테스트(PR #181): notification 은 Testcontainers 로 신청 → 이벤트 → 알림 한 번(재전달·옛 version 무시), 살 수 있으면 409, 알림 처리 트랜잭션이 상품 행을 잡고 있으면 신청이 기다렸다 거절, 동시 신청 6번이면 ACTIVE 하나, 상한 바로 아래에서 서로 다른 상품에 동시 신청해도 상한을 넘지 않음을 본다. 화면(PR #182)은 Playwright 가 신청 → 신청됨 → 알림 화면 목록 → 취소를 본다.

## 결과

CI e2e scheduler 모드 로그 (PR #182):

```
== 23a. 품절 상품에 재입고 알림 신청
  ok  신청 201, 다시 신청 200, 내 신청 목록에 있음
== 23b. 관리자 입고 → 신청자에게 재입고 알림 한 번
  ok  0초 안에 재입고 알림 (productId=01900000-0000-7000-8000-000000000005)
  ok  알림을 받은 신청은 목록에서 빠짐
== 23c. 살 수 있는 동안에는 신청하지 않음
  ok  입고된 상품 신청 409 (ALREADY_IN_STOCK)
== 23d. 다시 품절되면 새로 신청할 수 있고, 늦게 온 옛 '살 수 있음' 이벤트는 그 신청에 알리지 않음
  ok  다시 신청 201, 옛 이벤트 뒤에도 알림 1건 그대로·신청 남아 있음
== 23e. 신청을 취소하면 빠짐
  ok  취소 204, 목록에서 빠짐
시나리오 23 통과
```

같은 PR 의 e2e Debezium 모드(입고 → 알림 1초), k8s kind(Strimzi·Debezium, 2초)도 통과했다. Playwright(browser-e2e)도 통과했다.
