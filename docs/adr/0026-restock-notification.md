# ADR 0026. 재입고 알림: notification 이 신청을 갖고, `inventory.events` 의 "살 수 있음"으로 한 번 알린다

- 상태: 채택 (2026-12-03, PR #180~#182)
- 날짜: 2026-12-03

## 배경

후속 13(ADR 0025)으로 품절 상품은 주문할 수 없게 됐다. 사용자는 품절을 보면 "언제 다시 살 수 있나"를 알고 싶지만, 지금은 화면을 다시 열어 보는 수밖에 없다. ADR 0025 는 재입고 알림을 "하지 않는 것"으로 남겼다.

필요한 재료는 이미 있다.

- inventory 가 상품의 "살 수 있음 ↔ 품절" 전환을 `inventory.events` 의 `StockAvailabilityChanged(productId, inStock, version, occurredAt)` 로 낸다. 키는 상품 id 이고, `version` 은 상품별로 전환마다 1씩 오른다(ADR 0025)
- notification-service 는 `order.events` 를 받아 알림을 남기는 순수 소비자다(코레오그래피). 알림 목록 API 와 화면이 있다

같은 이벤트를 search(색인)와 notification(알림) 두 소비자가 각자 쓰게 된다. 이벤트 토픽은 "소비자 0~N, 발행자는 누가 받는지 모른다"는 규칙(AGENTS)을 그대로 보여 주는 예가 된다.

## 고려한 안

| | A. notification 이 신청을 갖는다 | B. inventory 가 신청을 갖고 알림 이벤트를 낸다 |
|---|---|---|
| 신청 저장 | notification DB | inventory DB |
| 흐름 | `inventory.events`(살 수 있음) → notification 이 신청자를 찾아 알림 | inventory 가 전환 때 신청자를 찾아 `RestockNotificationRequested` 를 냄 → notification |
| inventory 변경 | 없음 | 사용자 개념·신청 API·새 이벤트 |
| 이벤트 재사용 | 기존 이벤트 그대로 | 새 이벤트가 필요 |

- 신청은 "누가 무엇을 알고 싶어 하는가"라는 알림의 관심사다. 재고(수량·예약)를 지키는 inventory 가 사용자별 관심 목록을 가질 이유가 없다
- A 는 inventory 를 건드리지 않고, 후속 13 이벤트에 두 번째 소비자를 붙이는 것만으로 된다
- **A 로 한다**

## 결정

### 1. 신청: notification 이 갖는다 (`restock_subscriptions`)

- 신청 하나 = 사용자 하나·상품 하나·한 번 알림. id 는 UUIDv7(ADR 0018), 상태는 `ACTIVE` → `NOTIFIED`(알림을 보냄) 또는 `CANCELLED`(사용자가 취소)
- 같은 사용자·상품의 `ACTIVE` 신청은 하나뿐이다(부분 유니크). 다시 신청하면 있던 신청을 그대로 돌려준다(멱등, 201 대신 200). 알림을 받은 뒤(`NOTIFIED`) 다시 품절되면 새로 신청할 수 있다
- 사용자별 `ACTIVE` 신청은 최대 100개(남용 방지, 넘으면 409)
- API (Gateway `/api/notifications/**`, 로그인 필요, 사용자는 JWT `sub`, ADR 0008·0018)
  - `POST /notifications/restock-subscriptions` `{productId}` → 신청(이미 있으면 그것)
  - `DELETE /notifications/restock-subscriptions/{productId}` → 내 `ACTIVE` 신청 취소(없어도 204, 멱등)
  - `GET /notifications/restock-subscriptions/me` → 내 `ACTIVE` 신청 목록(상품 id·신청 시각)
- 상품이 있는지는 확인하지 않는다(inventory 도 확인하지 않는다, ADR 0019). 없는 상품이면 입고될 일이 없어 알림이 오지 않을 뿐이다
- **이미 살 수 있는 상품이면 신청을 받지 않는다(409).** notification 이 아래 2절의 읽기 모델로 판단한다. 읽기 모델이 모르는 상품(이벤트를 아직 받지 않음)은 품절로 보고 받는다(검색과 같은 기본값, ADR 0025)

### 2. 알림: `inventory.events` 의 "살 수 있음"을 받아 `ACTIVE` 신청자에게 한 번

- notification 이 `inventory.events` 를 구독한다. `StockAvailabilityChanged` 만 보고 관심 없는 타입은 건너뛴다. `type` 헤더가 없거나 비면, 키와 productId 가 다르면, version < 1 이거나 본문이 깨지면 DLT(이벤트 토픽 규칙, ADR 0012)
- 상품별 읽기 모델 `product_availability(product_id, in_stock, version)` 를 둔다. 이벤트의 version 이 저장된 것보다 클 때만 반영한다. 같은·옛 version(재전달, 처음 알림·다시 보내기 스크립트의 같은 version, 순서 뒤바뀜)은 건너뛴다. **이 비교가 멱등이다**(같은 이벤트가 두 번 와도 알림은 한 번)
- `inStock=true` 로 바뀌면 같은 트랜잭션에서
  1. 그 상품의 `ACTIVE` 신청을 모두 `NOTIFIED` 로 바꾸고
  2. 신청마다 알림(`RestockAvailable`)을 하나씩 남긴다. 알림은 신청 id 로 유니크라 두 번 생기지 않는다
- `inStock=false` 는 읽기 모델만 바꾼다(신청은 그대로 기다린다)
- **신청과 알림 처리는 같은 상품 행 락으로 줄 세운다.** 신청할 때도 `product_availability` 행을 `SELECT … FOR UPDATE`(없으면 만든 뒤)로 잠그고 `in_stock` 을 본다. 그래서 "알림 처리가 신청 목록을 읽은 뒤, 커밋 전에 들어온 신청"이 알림도 못 받고 이미 살 수 있는 상태로 남는 경우가 없다. 둘 중 늦은 쪽이 앞의 결과를 보고 판단한다(늦은 신청은 409, 늦은 알림 처리는 그 신청까지 포함)
- 알림은 구매를 보장하지 않는다. 재입고 수량보다 신청자가 많을 수 있고, 알림 문구도 "다시 구매할 수 있게 되었습니다(수량이 적으면 금방 품절될 수 있습니다)"로 쓴다. 주문은 지금처럼 주문 전 재고 확인과 Saga 재고 예약이 판단한다
- 실제 발송(메일·푸시)은 지금처럼 로그로 대신한다. 메시지에는 상품 이름을 넣지 않는다(notification 은 상품 이름을 모른다. 화면이 상품 id 로 이름을 붙인다)

### 3. 알림 테이블

- `notifications` 에 `product_id`·`subscription_id` 를 더하고 `order_id` 를 null 허용으로 바꾼다(V3). 주문 알림의 유니크(`order_id, type, cancellation_id`, NULLS NOT DISTINCT)는 `order_id` 가 있는 행에만 걸도록 부분 인덱스로 다시 만든다. 그대로 두면 주문이 없는 재입고 알림끼리 서로 충돌한다
- 재입고 알림은 `subscription_id` 로 유니크
- 알림 목록 응답에 `productId` 를 더한다(필드 추가). 재입고 알림은 `orderId` 가 null 이다

### 4. 서비스 구조

- notification-service 는 지금 "로직이 거의 없어" 단순 구조다(AGENTS 허용). 재입고는 규칙(사용자·상품당 하나, 개수 제한, 살 수 있으면 거절, 한 번만 알림)과 락이 있어, **새 기능 패키지 `restock` 만 헥사고날**(domain·application·adapter)로 만든다. 기존 주문 알림 코드는 그대로 둔다
- 쓰는 값 객체(`ProductId`·`UserId` 등)는 이 서비스 안에 따로 둔다(libs 공유 금지)

### 5. 화면

- 상품 상세: 품절이면 "재입고 알림 신청" 버튼. 신청했으면 "재입고 알림 신청됨 · 취소". 로그인이 필요하다
- 알림 화면: 재입고 알림은 상품 이름(상품 id 로 읽음)과 상품 상세 링크로 보인다. 내 재입고 알림 신청 목록과 취소를 같은 화면에 둔다
- 목록 카드에는 두지 않는다(카드가 복잡해짐)

### 6. 하지 않는 것

- 신청 순서대로 나눠 알리기·수량만큼만 알리기: 구매 보장이 아니므로 모두에게 한 번 알린다. 재입고 수량을 이벤트에 싣지도 않는다(ADR 0025: 수량은 싣지 않음)
- 실제 메일·푸시 발송: 지금 알림 기능 범위 밖 (알림 읽음 표시는 7절에서 더함)
- 상품 삭제 시 신청 정리: 삭제된 상품은 입고될 일이 없어 신청이 남아도 알림이 오지 않는다. 화면 목록에서는 이름을 못 읽은 상품으로 보인다

### 7. 알림 읽음 표시와 헤더 알림 종 (2027-01-02 추가)

알림 화면에 들어가 보기 전에는 새 알림이 온 것을 알 수 없어, 헤더에 안 읽은 개수와 최근 알림을 보인다.

- `notifications.read_at`(V4). null 이면 안 읽음. 이미 있던 알림은 읽은 것으로 두어 배포 직후 지난 알림이 숫자로 뜨지 않게 한다
- API (사용자는 JWT `sub`, 내 알림만)
  - `GET /notifications/me` 응답에 `readAt` 추가
  - `GET /notifications/me/unread-count` → `{count}`
  - `PUT /notifications/{id}/read` → 204. 이미 읽었어도 204 이고 처음 읽은 시각을 지킨다. 없거나 남의 알림이면 404
  - `PUT /notifications/me/read?lastId=` → 204. 화면에 보인 가장 최근 알림까지만 바꾼다. 그사이 새로 온 알림을 보지도 않고 읽음으로 만들지 않기 위해서다
    - 한계: id 는 저장 전에 만들어, 먼저 만들었지만 늦게 커밋된 알림(신청자가 많은 재입고)은 화면에 없었어도 함께 읽음이 될 수 있다. 드물고 알림은 목록에 남으므로 받아들인다
- 알림을 누를 때 읽음이 된다. 목록을 여는 것만으로는 읽음이 되지 않는다
- 개수는 화면을 옮길 때, 창으로 돌아올 때, 보고 있는 동안 1분마다 다시 읽는다. 웹소켓·SSE 는 연결을 들고 있을 만큼 급한 정보가 아니라 쓰지 않는다
  - 화면을 켜 두고 보고 있으면 이 조회로 Gateway 세션의 유휴 만료(2시간)도 미뤄진다. 다른 탭에 가려진 동안은 조회하지 않는다
  - 개수를 읽지 못하면(세션 만료 포함) 숫자만 빠지고 보던 화면은 그대로다
- 규칙과 락이 없는 단순한 조회·갱신이라 헥사고날 패키지로 옮기지 않고 기존 알림 코드에 둔다(4절)

## 순서

| 단계 | 범위 |
|---|---|
| 14-0 | 이 ADR, PROGRESS 후속 표, README ADR 목록 |
| 14-1 | notification: V3(신청·읽기 모델·알림 열), `restock` 패키지(신청 API, `inventory.events` 리스너, 상품 행 락), 알림 응답 `productId`. 테스트(중복·옛 version·신청과 알림의 경쟁·살 수 있으면 409·개수 제한·남의 신청). architecture·AGENTS 갱신 |
| 14-2 | 화면(상세 신청·취소, 알림 화면의 재입고 알림·신청 목록), Playwright, 시나리오 23(신청 → 관리자 입고 → 알림 한 번, 옛 이벤트 무시, 다시 품절 → 재입고면 새 신청만) |
| 14-3 | 마무리(PROGRESS·README, ADR 채택, 태그) |

## 결과

- 품절 상품을 본 사용자가 재입고를 기다릴 수 있다
- `inventory.events` 의 두 번째 소비자가 생긴다. 발행자(inventory)는 바뀌지 않는다
- notification 이 상품별 "살 수 있음" 읽기 모델을 하나 더 갖는다(search 색인과 별개). 같은 version 규칙으로 각자 걸러 낸다
- notification-service 에 헥사고날 패키지와 락이 생겨 "단순 구조"가 일부 바뀐다
