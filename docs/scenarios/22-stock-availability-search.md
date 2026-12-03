# 시나리오 22. 품절 검색 읽기 모델: 재고 전환 → inventory.events → search-service

상품 목록·검색에서 품절 여부를 상품마다 inventory 에 묻지 않고, 검색 색인이 함께 들고 있게 한다([ADR 0025](../adr/0025-stock-availability-read-model.md)). inventory 는 가용 재고가 0 이 되거나 0 에서 올라갈 때만 `StockAvailabilityChanged` 를 `inventory.events` 로 내고(outbox), search-service 가 같은 상품 문서에 `in_stock` 을 반영한다. 몇 초 늦을 수 있으므로 상세·주문 폼은 지금처럼 inventory 에서 바로 읽고, 최종 판정은 Saga 재고 예약이다.

## 구성

| | |
|---|---|
| 이벤트 | `StockAvailabilityChanged(productId, inStock, version, occurredAt)`, 토픽 `inventory.events`, 키 = 상품 id. 수량은 싣지 않는다(검색이 쓰는 것은 "살 수 있나" 하나) |
| 전환 감지 (inventory) | 예약: 조건부 UPDATE 가 가용을 0 으로 만들면 같은 UPDATE 안에서 `availability_version` 을 올리고 `RETURNING` 으로 받는다. 해제·반환·관리자 조정: 도메인 `Stock` 이 불러올 때와 비교한다. 재고 변경 + outbox = 한 트랜잭션 |
| 처음 한 번 | V10 이전부터 있던 행 중 가용이 있는 것은 알림 스케줄러(10초)가 version 1(살 수 있음)로 한 번 알린다(`FOR UPDATE SKIP LOCKED`, `OutboxWriter`). 품절 행은 알리지 않는다(받는 쪽 기본값이 품절) |
| 색인 (search) | 같은 문서에 상품 CDC(LSN)와 재고 이벤트(version) 두 원본이 쓰므로, 두 쓰기 모두 스크립트 업데이트(`_update` + painless + upsert, `retry_on_conflict`)로 하고 각자 `product_version`·`stock_version` 만 비교한다. 같은·옛 버전이면 `noop` |
| 순서가 뒤바뀌면 | 재고가 상품보다 먼저 오면 재고 전용 문서가 생기지만 검색에는 안 나온다(`name` 이 있는 문서만). 상품 삭제 표시는 뒤에 온 재고 이벤트가 지우지 않는다 |
| 기존 색인 | 재색인 없음. 이 전에 외부 버전으로 쓴 문서(`product_version` 없음 + 상품 필드나 삭제 표시 있음)는 처음 쓸 때 ES `_version`(= LSN)을 `product_version` 으로 옮겨 적는다 |
| 검색 API | 결과 항목에 `inStock`(재고 정보가 없으면 false), 조건에 `inStockOnly`(기본 false). 정렬은 그대로(품절을 뒤로 보내지 않음) |
| 영구 오류 | `type` 헤더가 없거나 비면, 키와 productId 가 다르면, version < 1 이면, 본문이 깨지면 `inventory.events.DLT`. 관심 없는 타입은 건너뜀. ES 장애는 제자리 재시도 |
| 지표 | `search_stock_indexed_total{result=applied|skipped}` |
| 다시 보내기 | 색인을 잃었으면 `scripts/resend-stock-availability.sh`: 지금 상태를 같은 version 으로 다시 넣는다(이미 반영된 곳은 건너뜀) |

## 재현

```bash
docker compose -f infra/docker-compose.yml up -d --wait
# inventory·product·search-service, gateway 기동 뒤
CONNECTORS=product-cdc bash scripts/register-connectors.sh
bash scripts/smoke-stock-availability.sh
```

k8s(kind): `KAFKA_EXEC="kubectl -n commerce exec -i commerce-dual-role-0 --" KAFKA_BOOTSTRAP=localhost:9092 bash scripts/smoke-stock-availability.sh`

## 확인하는 것 (`scripts/smoke-stock-availability.sh`, CI e2e 두 relay 모드·k8s kind)

| | 기대 |
|---|---|
| 22a 처음 상태 | 재고 있는 시드(키보드)는 `inStock=true`(처음 한 번 알림), 재고 0 인 시드 5(모니터암)는 `inStock=false`. `inStockOnly=true` 면 모니터암이 빠진다 |
| 22b 입고 | 관리자가 모니터암에 3개 입고하면 몇 초 안에 `inStock=true`, `inStockOnly` 에도 나온다 (걸린 초를 출력) |
| 22c 차감 | 0 까지 빼면 몇 초 안에 `inStock=false` |
| 22d 옛 이벤트 | 토픽에 version 1, `inStock=true` 인 옛 이벤트를 직접 넣어도 품절이 되돌아가지 않는다 |

자동 테스트(PR #175·#176): inventory 는 Testcontainers 로 동시 예약 8건이 마지막 재고를 다 팔아도 품절 이벤트가 정확히 한 번인지, search 는 실제 Elasticsearch 로 재고 먼저·상품 먼저·옛 version·삭제 뒤 재고·`inStockOnly`·옛 외부 버전 문서 이전을 본다.

## 결과

CI e2e scheduler 모드 로그 (PR #176):

```
== 22a. 처음 상태: 재고 있는 시드는 살 수 있음, 재고 0 인 시드는 품절
  ok  키보드 inStock=true, 모니터암 inStock=false, 품절 제외 시 모니터암 빠짐
== 22b. 입고 → 몇 초 안에 살 수 있음
  ok  1초 안에 inStock false → true
== 22c. 0 까지 차감 → 품절
  ok  1초 안에 inStock true → false
== 22d. 늦게 온 옛 이벤트는 무시
  ok  옛 이벤트(version 1, inStock=true) 무시, 품절 유지
시나리오 22 통과
```

같은 PR 의 e2e Debezium 모드(전환 1초·1초), k8s kind(Strimzi·Debezium, 전환 2초·1초)도 통과했다.

화면(PR #178)은 Playwright 가 본다: 목록에서 재고 있는 시드는 "구매 가능", 재고 0 인 시드는 "품절"이고 주문 버튼이 꺼져 있으며, "품절 제외"를 켜면 빠진다.

### 함께 바뀐 시나리오: 품절 주문 (smoke-saga 2·2b, PR #177)

```
== 2. 품절 상품 포함 주문 -> 409 (주문 전 재고 확인, ADR 0025), 주문을 만들지 않음
  ok  품절 주문 응답 = 409
  ok  insufficientStock = [01900000-0000-7000-8000-000000000005 요청 1, 가용 0]
  ok  상품 2 available = 100
== 2b. 마지막 1개를 둘이 동시에 -> 하나 COMPLETED, 하나는 재고 예약 실패로 CANCELLED (Saga 보상)
  ok  진 쪽 cancelReason = insufficient stock: productId=01900000-0000-7000-8000-000000000005
  ok  시드 5 available (이긴 쪽이 가져감) = 0
```

주문 전 확인은 둘 다 통과했고(예약은 그 뒤 Kafka 로 일어남), 재고를 지킨 것은 Saga 재고 예약의 조건부 UPDATE 다.
