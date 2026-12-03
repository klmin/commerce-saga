# ADR 0025. 품절을 검색 읽기 모델로: inventory 가 "재고 있음 ↔ 품절" 전환만 이벤트로, search 가 색인에 반영

- 상태: 채택 (2026-12-03, PR #173~#178. 동기 호출 공통 구성은 ADR 0016 보완 PR #174)
- 날짜: 2026-12-03

## 배경

화면은 이미 품절을 보여 준다. 사용자 화면이 목록 카드·상품 상세·주문 폼에서 상품마다 `GET /api/stocks/{id}`(inventory)를 불러 "품절 / N개 남음 / 재고 N개"를 표시한다. 그래도 남은 문제가 셋 있다(PROGRESS 5절 한계, 2026-12-03 사용자 결정으로 후속 13).

1. 관리자가 새로 등록하고 아직 입고하지 않은 상품은 재고 행이 없다. `GET /stocks/{id}` 가 404 라 화면에 "품절"이 아니라 "재고 확인 불가"로 나온다
2. 목록 카드마다 재고를 따로 부른다. 상품 20개면 요청 20번이고, 검색 결과 페이지가 바뀔 때마다 다시 부른다
3. 재고는 검색 색인에 없다. "품절 제외"로 거르거나, 판매 가능한 상품부터 보여 줄 수 없다

지금 구조에서 확인한 것:

- 재고(`stocks`: `product_id`·`available`·`reserved`·`updated_at`)는 inventory 만 가진다. `available` 이 바뀌는 곳은 예약(조건부 UPDATE, ADR 0023)·해제·반환(통째·줄 단위, ADR 0020·0024)·관리자 증감(ADR 0019)이다
- 검색은 `product.cdc.products`(테이블 CDC, ADR 0010)를 search-service 가 받아 Elasticsearch 에 색인한다. 문서 id = 상품 id, 원본 LSN 을 **외부 버전**(`version_type=external`)으로 써서 재전달·순서 뒤바뀜이 색인을 되돌리지 못하게 한다. 문서 쓰기는 통째로 바꾸는 `PUT _doc` 이다
- 사용자 화면의 첫 목록(검색 조건 없음)은 product-service 의 `GET /products` 로, 조건이 있으면 search-service 로 읽는다
- 품절 상품도 주문할 수 있다. 재고 예약 단계에서 실패해 주문이 취소되는 과정을 보여 주려고 일부러 막지 않았다(화면 안내 문구)

## 결정

### 1. inventory 는 "재고 있음 ↔ 품절" 전환만 이벤트로 낸다 (`inventory.events`)

- 새 이벤트 `StockAvailabilityChanged(productId, inStock, version, occurredAt)` 를 `inventory.events` 에 outbox 로 낸다(재고 변경 + outbox = 한 트랜잭션). 토픽은 inventory 소유, **키는 상품 id** 다(주문과 상관없는 상품 단위 사실. `auth.events` 의 userId 와 같은 예외로 AGENTS·`Topics` 에 적는다)
- `inStock` = `available > 0`. **바뀔 때만** 낸다: 예약으로 0 이 되면 `false`, 해제·반환·입고로 0 에서 올라가면 `true`. 재고 행이 처음 생길 때(관리자 첫 입고)는 그 결과로 한 번 낸다
- `version` 은 상품별로 전환마다 1씩 오르는 값이다. `stocks.availability_version`(V10)에 두고, 전환을 일으킨 **같은 UPDATE 안에서** 올린다. 행 락 순서 = 커밋 순서라 version 은 커밋 순서와 같다. 받는 쪽은 이 값으로 늦게 온·중복된 이벤트를 거른다
- 예약의 조건부 UPDATE(ADR 0023)는 `RETURNING` 으로 바뀐 뒤 `available` 과 `availability_version` 을 받아, 0 이 됐을 때만 outbox 를 더 쓴다. 엔티티로 바꾸는 경로(해제·반환·관리자 증감)는 도메인 `Stock` 이 전후를 비교해 알린다
- 남은 수량은 싣지 않는다. 매 예약마다 내면 인기 상품 하나에 초당 수백 건(시나리오 18)이 검색으로 흐르는데, 검색이 쓰는 것은 "살 수 있나" 하나다. "N개 남음"은 상세 화면이 지금처럼 inventory 에서 바로 읽는다
- 처음 한 번: V10 은 열만 더한다(기본 0 = 아직 알리지 않음). 앱의 알림 스케줄러(기본 10초)가 **version 0 이고 가용이 있는 행**(V10 이전 행·시드)을 `FOR UPDATE SKIP LOCKED` 로 잠가 version 1 로 올리고, 같은 트랜잭션에서 "살 수 있음" 이벤트를 `OutboxWriter` 로 쓴다(2026-12-03 13-1 에서 바꿈)
  - 마이그레이션이 outbox 에 직접 넣으면 relay 방식을 몰라 Debezium 모드의 "넣고 지운다"를 지킬 수 없다(행이 남음). `OutboxWriter` 는 relay 방식대로 쓰고, Debezium slot 이 아직 없으면 롤백한다. 그러면 다음 주기에 다시 한다
  - 품절인 행(version 0, 가용 0)은 알리지 않는다. 받는 쪽은 재고 정보가 없으면 품절로 본다(아래 2절). 이런 행이 0 에서 올라가면 그때 전환으로 version 1 이 나간다
  - 잠근 동안 온 예약은 기다렸다가 version 1 을 보고 다음 전환을 version 2 로 낸다. 알릴 행이 없으면 빈 UPDATE 한 번이다
- 색인을 잃었을 때 다시 보내는 스크립트 `scripts/resend-stock-availability.sh` 를 둔다. 같은 version 으로 다시 넣으므로 이미 반영된 곳에서는 건너뛴다. 이 DB 에 outbox slot 이 있으면 `OutboxWriter` 처럼 넣고 같은 트랜잭션에서 지운다

### 2. search 는 같은 문서에 재고 필드를 더하고, 두 원본의 버전을 따로 비교한다

- 상품 문서에 `in_stock`(boolean)·`stock_version`(long)을 더한다(필드 추가, `PUT _mapping`). `inventory.events` 를 받아 반영한다
- 원본이 둘(상품 CDC 의 LSN, 재고 이벤트의 version)이라 문서 하나의 외부 버전으로는 순서를 지킬 수 없다. 그래서 두 쓰기를 모두 **스크립트 업데이트**(`_update` + painless + upsert, `retry_on_conflict`)로 바꾸고, 각자 자기 버전 필드만 비교한다
  - 상품 CDC: `product_version`(= LSN)보다 크면 상품 필드를 바꾸고, 아니면 `noop`. 재고 필드는 건드리지 않는다
  - 재고 이벤트: `stock_version` 보다 크면 `in_stock` 을 바꾸고, 아니면 `noop`. 상품 필드는 건드리지 않는다
  - 상품이 아직 색인되지 않았으면 재고 이벤트는 재고 필드만 가진 문서를 만든다. 검색은 상품 필드(`name`)가 있고 삭제 표시가 없는 문서만 보여 준다. `product_version` 유무로 거르지 않는다(옛 문서는 쓰기가 오기 전까지 `product_version` 이 없지만 그대로 검색에 나와야 한다)
  - 상품 삭제(tombstone)는 지금처럼 `deleted` 표시 문서로 남겨 옛 행이 되살리지 못하게 한다. 뒤에 온 재고 이벤트도 `deleted` 를 지우지 않는다
- 기존 색인(`products-v1`)은 새로 만들지 않는다. 이 ADR 전에 쓴 문서는 ES `_version` 이 곧 그 문서의 LSN 이므로, 스크립트는 **옛 문서일 때만** `ctx._version` 을 상품 버전으로 먼저 옮겨 적고 비교한다(어느 쪽 쓰기가 먼저 와도). 재색인·검색 공백이 없다
  - 옛 문서 = `product_version` 이 없고, 상품 필드(`name`)나 삭제 표시(`deleted`)가 있는 문서. 옮겨 적은 뒤에는 `product_version` 이 있어 다시 옮기지 않는다
  - 재고 이벤트가 먼저 만든 재고 전용 문서는 상품 필드도 삭제 표시도 없으므로 옮기지 않는다. 그 문서의 `_version` 은 재고 쓰기로 오른 내부 값이라 LSN 이 아니다. 실제 상품 CDC 가 올 때까지 `product_version`·`name` 없이 남아 검색에 나오지 않는다(inventory 는 상품이 있는지 확인하지 않으므로 끝내 오지 않을 수도 있다, ADR 0019)
- 재고 정보가 없는 문서(`in_stock` 없음)는 **품절**로 본다. inventory 에 행이 없으면 주문해도 재고 예약이 실패하기 때문이다(배경 1)
- 멱등: 버전 비교가 곧 멱등이다(search 는 DB 가 없다, ADR 0010). `type` 헤더가 없으면 DLT, 관심 없는 타입은 건너뛴다(이벤트 토픽 규칙). 본문이 계약과 다르면 DLT, ES 장애는 제자리 재시도(ADR 0012)

### 3. 검색 API·화면

- 검색 결과 항목에 `inStock` 을 더하고(필드 추가), 조건에 `inStockOnly`(기본 false)를 더한다. 정렬은 그대로 두고 품절 상품을 뒤로 보내지 않는다(지금 정렬의 뜻을 바꾸지 않음)
- 사용자 화면의 첫 목록도 search-service 로 읽는다(검색어 없음 = 전체). 카드의 품절 표시는 결과의 `inStock` 으로 하고, 상품마다 재고를 부르지 않는다. 검색이 503 이면 지금처럼 product 목록 + 상품별 재고로 대신한다
- 목록에 "품절 제외" 선택을 둔다
- 상품 상세·주문 폼은 지금처럼 inventory 에서 바로 읽는다(정확한 수량, 주문 직전). 검색 색인은 몇 초 늦을 수 있다
- inventory `GET /stocks/{id}` 는 행이 없으면 404 대신 `available = 0` 을 준다. inventory 는 상품이 있는지 확인하지 않으므로(ADR 0019) "행 없음 = 팔 수 있는 재고 0" 이 맞다. 화면의 "재고 확인 불가"는 호출 실패일 때만 남는다
- **품절 상품은 주문을 받지 않는다. 재고를 지키는 최종 관문은 그대로 Saga 의 재고 예약이다**(2026-12-03 사용자 결정. 처음 안의 "품절도 주문 허용"을 바꿈)
  - 화면: 상세·주문 폼은 inventory 의 실시간 재고로 가용이 0 이면 주문 버튼을 끈다. 시연용 "품절도 주문됨" 안내는 지운다
  - 서버: order 가 주문을 만들기 전에 inventory `GET /stocks?ids=`(여러 상품 한 번에, 최대 50, 행이 없으면 0)를 동기로 확인해, 가용이 주문 수량보다 적으면 **409**(`insufficientStock`: 상품·요청 수량·가용 수량)로 바로 거절한다(fast fail). 가격 확인(ADR 0016) 다음, 트랜잭션 전이라 주문도 Idempotency-Key 도 남지 않는다. 타임아웃은 1초(짧게, 막지 않을 확인이라). 건너뛴 수는 `order_stock_check_skipped_total{reason}`. 확인 자체가 실패하면(타임아웃·5xx·서킷 열림) **확인을 건너뛰고 주문을 받는다**(fail-open). 상태를 바꾸지 않는 조회라 "결과 모름"이 없고, 뒤에서 Saga 재고 예약이 같은 판단을 다시 하므로 초과 판매가 없다. 막으면 inventory 장애가 새 주문 장애로 번진다(ADR 0000 장애 격리). 호출 방식·서킷 브레이커는 ADR 0016 의 "서비스 간 동기 호출 공통 구성"을 따른다. Saga 리스너 안에서는 부르지 않는다
  - 확인과 예약 사이의 경쟁(마지막 1개를 둘이 동시에)은 지금처럼 Saga 가 재고 부족으로 보상한다. 보상 시연은 이 경쟁으로 한다(`smoke-saga.sh` 2b: 마지막 1개를 두 사용자가 동시에 주문 → 하나 완료, 하나 재고 예약 실패로 취소)
  - 실무에서 흔한 "결제 직전 동기 재고 예약"은 쓰지 않는다. 다른 서비스의 상태(예약)를 동기 HTTP 로 바꾸게 되고(ADR 0000), 주문 저장 실패 시 잡힌 재고를 풀 장치가 따로 필요하다

### 4. 하지 않는 것

- 재고 테이블 CDC(`inventory.cdc.stocks`): 예약마다 행이 바뀌어 메시지가 너무 많고, `reserved` 같은 내부 열까지 계약이 된다. 전환은 비즈니스 판단이라 inventory 코드가 outbox 로 내는 편이 맞다
- search 가 inventory 를 동기로 부르기: 서비스 간 동기 조회 규칙에 어긋나고, 검색이 inventory 장애에 묶인다
- "N개 남음" 같은 수량 구간 색인, 품절 상품 뒤로 정렬, 재입고 알림: 필요해지면 같은 이벤트에 필드를 더하거나 새 타입으로 한다

## 순서

| 단계 | 범위 |
|---|---|
| 13-0 | 이 ADR, PROGRESS 후속 표, README ADR 목록 |
| 13-1 | 계약 `StockAvailabilityChanged`·`Topics.INVENTORY_EVENTS`(키 규칙 문서). inventory: V10(`availability_version`), 처음 한 번 알림 스케줄러, 전환 감지(조건부 UPDATE `RETURNING`·도메인), outbox, `GET /stocks/{id}` 행 없음 = 0, 다시 보내기 스크립트. 토픽 생성(compose·Helm), Debezium 라우팅 확인. 통합 테스트(동시 예약으로 0 이 될 때 이벤트 한 번, 해제로 다시 true) |
| 13-2 | search: 두 쓰기를 스크립트 업데이트로, `inventory.events` 리스너, `inStock`·`inStockOnly`. 통합 테스트(순서 뒤바뀜·중복·상품보다 먼저 온 재고·삭제 뒤 재고·기존 v1 문서). 시나리오 22 |
| 13-2b | inventory `GET /stocks?ids=`. order: 주문 전 재고 확인(HTTP Interface `inventory` 그룹 + 서킷 브레이커, 모자라면 409, 확인 실패면 건너뜀). 건너뛴 건수 메트릭. 화면: 409 재고 안내, "품절도 주문됨" 문구 정리. 시나리오: smoke-saga 2 를 409 로, 2b(마지막 1개 경쟁 → Saga 보상) 추가, Playwright 품절 주문 409 |
| 13-3 | 사용자 화면: 첫 목록을 검색으로, 카드 품절은 `inStock`, "품절 제외", 검색 503 이면 지금 방식. 상세·주문 폼은 가용 0 이면 주문 버튼을 끈다. e2e(새 상품 품절 → 관리자 입고 → 몇 초 안에 재고 있음) |
| 13-4 | 마무리(PROGRESS·README, 태그) |

## 결과

- 목록이 상품 수만큼 inventory 를 부르지 않는다. 새로 등록하고 입고하지 않은 상품은 "품절"로 보인다
- "품절 제외"로 거를 수 있다. 재고 변화가 이벤트 → 읽기 모델로 검색에 들어가는 경로(AGENTS "먼저 이벤트로 받아 자기 DB 에 읽기 모델")를 하나 더 보여 준다
- 목록의 품절 표시는 몇 초 늦을 수 있다(최종 판정은 재고 예약). 상세·주문 폼은 실시간이다
- search 의 색인 쓰기가 외부 버전 `PUT` 에서 스크립트 업데이트로 바뀐다. 버전 비교를 ES 가 아니라 스크립트가 하므로 테스트로 지킨다
- inventory 에 상품 단위 키를 쓰는 이벤트 토픽이 생긴다(주문 키 규칙의 두 번째 예외)
