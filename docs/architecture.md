# 아키텍처

commerce-saga 의 구조를 한 문서로 모은 것. 결정의 이유는 각 ADR 에 있고, 여기서는 **지금 무엇이 어떻게 연결돼 있는지**만 적는다. 기준: 후속 9 완료(`v0.10-catalog`).

## 1. 한눈에

```mermaid
flowchart TB
    browser([브라우저]) --> edge[앞단\nCaddy · k8s Gateway API]

    subgraph entry [들어오는 곳]
        spa[화면 SPA 3개\nweb · admin · auth]
        gw[gateway\nBFF · 토큰 릴레이 · rate limit]
        auth[auth-service\nSAS · 로그인 · JWT 발급]
    end
    edge --> spa
    edge --> gw
    edge --> auth
    gw -- "토큰 교환·갱신" --> auth

    subgraph sync [Gateway 가 HTTP 로 부르는 서비스]
        order[order-service\nSaga 오케스트레이터 · 장바구니]
        product[product-service\n상품 · 가격 · 카테고리 · 이미지]
        search[search-service\n상품 검색]
    end
    gw --> order
    gw --> product
    gw --> search
    order -. "주문 때 가격 조회 (동기)" .-> product
    order -. "주문 전 재고 확인 (동기, 실패 시 건너뜀)" .-> inventory
    order -. "주문 전 쿠폰 확인 (동기, 사용자 토큰, 실패 시 건너뜀)" .-> coupon

    kafka{{Kafka\n커맨드 · 응답 · 이벤트 · CDC}}
    order <-->|"outbox → *.command / *.reply"| kafka
    product -. "products 테이블 CDC" .-> kafka
    kafka -. "product.cdc.products" .-> search
    kafka -. "inventory.events" .-> search
    kafka -. "review.events" .-> search
    kafka -. "sales.events" .-> search
    kafka -. "inventory.events (재입고 알림)" .-> notification
    auth -- "auth.events" --> kafka
    inventory -- "inventory.events (품절 전환)" --> kafka

    subgraph async [메시지로만 움직이는 서비스]
        inventory[inventory-service\n재고 예약 · 반환]
        point[point-service\n포인트 차감 · 환불]
        payment[payment-service\n가짜 PG·토스 · 보정 · 환불]
        notification[notification-service\n알림]
        coupon[coupon-service\n쿠폰 사용 · 복원]
    end
    kafka <--> inventory
    kafka <--> coupon
    kafka <--> point
    kafka <--> payment
    kafka --> notification
```

세 가지만 기억하면 된다.

1. **상태 변경은 메시지로만.** 재고·포인트·결제를 바꾸는 일은 전부 order-service 의 Saga 가 Kafka 커맨드로 시키고, 응답으로 다음 단계를 정한다.
2. **모든 발행은 outbox 를 거친다.** 비즈니스 변경과 발행할 메시지를 한 트랜잭션에 저장하고, relay(Debezium 또는 스케줄러)가 Kafka 로 옮긴다.
3. **받는 쪽은 멱등이다.** 메시지는 적어도 한 번 오므로, 같은 메시지가 여러 번 와도 한 번만 반영한다.

## 2. 서비스와 저장소

| 서비스 | 포트 | 역할 | 자기 저장소 | 받는 것 | 내는 것 |
|---|---|---|---|---|---|
| gateway | 8000 | BFF: 화면 로그인(세션에 토큰), `/api/<자원>/**` → 서비스(토큰 릴레이), JWT 1차 검증·역할·사용자별 rate limit | Redis(세션·rate limit) | 브라우저 HTTP | - |
| auth-service | 8086 | Spring Authorization Server(OIDC): 로그인·가입·SSO 세션·JWT(RS256) 발급·JWKS·로그인 기기 | `auth_db`, Redis(SSO 세션) | 브라우저 폼, Gateway 토큰 요청 | `auth.events` |
| order-service | 8081 | 주문 애그리거트, 주문 Saga 오케스트레이터(상태를 DB 에 저장), 장바구니, 주문 취소 | `order_db` | HTTP, `*.reply`, `payment.events`(환불 상태 읽기 모델 `order_refunds`, ADR 0045) | `inventory/point/payment.command`, `order.events` |
| inventory-service | 8082 | 재고 예약·해제·반환, 판매 확정, 관리자 입고·차감 | `inventory_db` | `inventory.command`, `order.events` | `inventory.reply`, `inventory.events`(살 수 있음 ↔ 품절 전환, ADR 0025) |
| point-service | 8083 | 포인트 계정·차감·환불 | `point_db` | `point.command`, `auth.events` | `point.reply` |
| payment-service | 8084 | PG 결제·취소(가짜 PG 기본, `payment.gateway=toss` 면 토스페이먼츠 테스트 결제, 화면 결제창 설정 `GET /payments/checkout`, ADR 0043), 서킷 브레이커, 결과 모름 보정, 장애 주입, 환불 상태 이벤트·거절된 환불의 관리자 재시도(ADR 0045) | `payment_db` | `payment.command` | `payment.reply`, `payment.events` |
| notification-service | 8085 | 주문 결과 알림, 재입고 알림 신청·알림, 알림 읽음 표시 (ADR 0026) | `notification_db` | `order.events`, `inventory.events` | - |
| product-service | 8087 | 상품·가격·카테고리·대표 이미지, 관리 이력, 공개 조회 API | `product_db`, RustFS(이미지) | HTTP | (테이블 CDC 만) |
| search-service | 8089 | 상품 검색 읽기 모델(품절 여부 포함, ADR 0025) | Elasticsearch | `product.cdc.products`, `inventory.events`, `review.events`(별점순, ADR 0054), `sales.events`(판매순, ADR 0064) | - |
| coupon-service | 8090 | 정액 쿠폰 생성(관리자)·선착순 받기, 주문의 쿠폰 사용·복원 (ADR 0028), 신규가입 쿠폰 (ADR 0057), 이벤트·홈 배너·공지·팝업 (ADR 0059) | `coupon_db` | HTTP, `coupon.command`, `auth.events` | `coupon.reply` |

- Postgres 는 로컬에서 하나지만 서비스마다 DB 와 계정이 따로다. 다른 서비스 DB 에 접근하지 않는다
- 서비스끼리 모듈을 공유하지 않는다. 공유는 `libs/messaging-contract`(메시지 스키마)와 `libs/outbox`(인프라)뿐
- 밖으로 나가는 id(주문·사용자·상품·결제·알림·메시지)는 앱이 저장 전에 만드는 UUIDv7 ([ADR 0018](adr/0018-uuidv7-ids.md))

## 3. 통신 규칙

| 종류 | 토픽 | 수신자 | 예 |
|---|---|---|---|
| 커맨드 (명령, 응답 기대) | `<받는 서비스>.command` | 하나 | `inventory.command`: `ReserveStock`·`ReleaseStock`·`ReturnStock`·`ReturnStockLines` / `point.command`: `UsePoint`·`RefundPoint`·`RefundPointPartially` / `payment.command`: `Pay`·`CancelPayment`·`RefundPaymentPartially` |
| 응답 | `<응답 서비스>.reply` | 오케스트레이터만 | `StockReserved`·`StockReservationFailed`·`StockReleased`·`StockReturned`·`StockLinesReturned`, `PointUsed`·`PointUseFailed`·`PointRefunded`·`PointPartiallyRefunded`, `PaymentApproved`·`PaymentFailed`·`PaymentCancelled`·`PaymentPartiallyRefunded` |
| 이벤트 (과거형 사실) | `<내는 서비스>.events` | 0~N | `order.events`: `OrderCompleted`·`OrderCancelled`·`OrderPartiallyCancelled` / `auth.events`: `UserRegistered` / `inventory.events`: `StockAvailabilityChanged` / `review.events`(order-service 가 냄): `ProductRatingChanged` / `sales.events`(order-service 가 냄): `ProductSalesChanged` / `payment.events`: `RefundStarted`·`RefundCompleted`·`RefundFailed`(ADR 0045, order 가 환불 상태 읽기 모델로) |
| 테이블 CDC (읽기 모델 복제) | `<소유 서비스>.cdc.<테이블>` | 0~N | `product.cdc.products` (Debezium, 비즈니스 코드가 내지 않음) |
| 처리 불가 | `<토픽>.DLT` | 운영 도구 | `scripts/dlt.sh` 로 조회·재처리 |

- 메시지 키 = `orderId` (주문 단위 순서). `auth.events` 는 `userId`, `product.cdc.products`·`inventory.events`·`review.events`·`sales.events` 는 상품 id ([ADR 0005](adr/0005-message-key-and-topic-rules.md))
- 헤더: `id`(= 보낸 쪽 outbox id, 멱등 키), `type`(메시지 종류), `traceparent`(trace 문맥)
- 스키마는 필드 추가만. 삭제·이름·타입·의미 변경은 새 타입으로
- 동기 HTTP 는 이 경우뿐
  - 브라우저 → Gateway → 서비스 (조회와 사용자 요청 접수)
  - 주문 생성 때 order → product 가격 조회 ([ADR 0016](adr/0016-order-price-sync-query.md)). 화면 가격과 다르면 409, product 가 멈추면 새 주문만 503
  - 주문 생성 때 order → inventory 재고 확인 ([ADR 0025](adr/0025-stock-availability-read-model.md)). 모자라면 409, 확인할 수 없으면(타임아웃·오류·서킷 열림) 건너뛰고 주문을 받는다. 재고를 지키는 것은 Saga 재고 예약이다
  - 쿠폰을 고른 주문은 order → coupon 쿠폰 확인 ([ADR 0030](adr/0030-order-coupon-precheck.md)). 사용자 토큰을 그대로 싣고, 쓸 수 없으면 409(`couponRejection`), 확인할 수 없으면 건너뛰고 주문을 받는다. 쿠폰을 지키는 것은 Saga 쿠폰 단계다
  - 세 호출 모두 HTTP Interface + 서킷 브레이커(ADR 0016 보완). Saga 리스너 안에서는 동기 조회를 하지 않는다
- 외부 시스템(PG, RustFS)은 그 서비스의 `adapter.out` 에서 트랜잭션 밖으로 부른다. 돈을 바꾸는 호출이 타임아웃이면 실패가 아니라 "결과 모름"으로 두고 조회로 확정한다 ([ADR 0007](adr/0007-saga-timeout.md))

## 4. 주문 Saga

```mermaid
sequenceDiagram
    autonumber
    participant B as 브라우저
    participant G as gateway
    participant O as order-service
    participant P as product-service
    participant K as Kafka
    participant I as inventory
    participant Pt as point
    participant Pay as payment

    B->>G: POST /api/orders (세션 쿠키, Idempotency-Key)
    G->>O: POST /orders (Bearer JWT)
    O->>P: 가격 조회 (동기)
    O->>I: 재고 확인 (동기, 모자라면 409, 실패 시 건너뜀)
    O->>O: 주문 + Saga(RESERVING_STOCK) + outbox(ReserveStock) 한 트랜잭션
    O-->>B: 201 주문 (PENDING, 화면은 1초마다 상태 조회)
    O--)K: relay: ReserveStock
    K--)I: ReserveStock
    I--)K: StockReserved (예약 + outbox 한 트랜잭션)
    K--)O: StockReserved → USING_POINT
    O--)Pt: UsePoint
    Pt--)O: PointUsed → PAYING
    O--)Pay: Pay
    Pay--)O: PaymentApproved → COMPLETED
    O--)K: order.events: OrderCompleted
    K--)I: 판매 확정
```

상태 전이 ([ADR 0003](adr/0003-orchestration-for-main-saga.md), [ADR 0007](adr/0007-saga-timeout.md), [ADR 0020](adr/0020-order-cancellation.md), [ADR 0024](adr/0024-partial-cancellation-and-return.md), [ADR 0028](adr/0028-coupon-saga-step.md), [ADR 0043](adr/0043-toss-payments-test-integration.md)):

```
정방향:       RESERVING_STOCK -> USING_COUPON -> USING_POINT -> AWAITING_PAYMENT -(결제 인증)-> PAYING -> COMPLETED
보상:         (실패) -> REFUNDING_POINT -> RESTORING_COUPON -> RELEASING_STOCK -> CANCELLED
결제 대기:    AWAITING_PAYMENT -(시간 지남·사용자 취소)-> REFUNDING_POINT -> RESTORING_COUPON -> RELEASING_STOCK -> CANCELLED
결제 포기:    PAYING -(응답 없음)-> CANCELLING_PAYMENT -> REFUNDING_POINT -> RESTORING_COUPON -> RELEASING_STOCK -> CANCELLED
부분 취소:    COMPLETED -> PARTIAL_REFUNDING_PAYMENT -> PARTIAL_REFUNDING_POINT -> PARTIAL_RESTORING_COUPON
              -> PARTIAL_RETURNING_STOCK -> COMPLETED (남은 줄 있음) / CANCELLED (모든 줄 취소)
(쿠폰이 없거나 쓰지 않았으면 쿠폰 단계, 포인트 0 이면 포인트 단계, 결제 0 이면 결제 대기·결제 단계를 건너뛴다.
 결제 대기는 사용자가 결제창에서 인증하면 POST /orders/{id}/payment 로 끝난다. 결제를 승인하지 않았으니 결제 취소 없이 보상한다.
 쿠폰 복원은 보상과 마지막 줄까지 취소하는 취소 건에서만. 부분 취소는 줄의 할인 몫만큼 덜 환불하고 쿠폰은 그대로)
(ADR 0020 의 완료 후 취소 COMPLETED -> CANCELLING_PAYMENT -> REFUNDING_POINT -> RETURNING_STOCK -> CANCELLED 는
 배포 전에 시작된 Saga 만 끝낸다. 새 완료 후 전체 취소는 "남은 줄 전부"의 부분 취소다)
```

- 보상은 정방향의 역순이다. 보상 커맨드는 여러 번 와도, 앞 단계가 없었어도 안전하고 항상 같은 응답을 보낸다
- Saga 는 지금 단계에서 기다리는 응답이 아니면 무시한다. 늦게 온 응답으로 상태가 되돌아가지 않는다
- 응답이 없으면 단계 타임아웃 스캔이 재전송하고, 오래가면 포기하고 역순 보상한다. 결제는 PG 조회로 확정하고, 포기 뒤 늦게 승인된 결제는 자동 환불한다
- 진행 중 취소는 요청만 기록하고 다음 정방향 응답에서 보상으로 돌린다. 완료 후 취소·반품은 줄 단위 "취소 건"으로 같은 Saga 의 부분 취소 단계로 간다(완료 후 7일까지, 한 번에 하나, 현금부터 환불). 응답의 취소 건 id 가 지금 취소 건과 다르면 무시한다
- 부분 취소가 끝나면 `OrderPartiallyCancelled`, 마지막 줄까지 취소되면 `OrderCancelled`(afterCompletion) 만 낸다
- 후속 처리(알림, 판매 확정)는 `order.events` 코레오그래피다

## 5. Outbox · 멱등 · 실패 처리

```mermaid
flowchart LR
    subgraph tx [한 트랜잭션]
        biz[비즈니스 변경] --- ob[(outbox 행\naggregatetype = 토픽\naggregateid = 키\ntype · payload · traceparent)]
    end
    ob --> relay{relay}
    relay -- "기본" --> dbz[Debezium\nOutbox Event Router]
    relay -- "옵션" --> sch[스케줄러\nFOR UPDATE SKIP LOCKED]
    dbz --> k{{Kafka}}
    sch --> k
    k --> c[컨슈머\n트랜잭션 첫 줄에서\nprocessed_message INSERT]
    c -- "이미 있음" --> skip[건너뜀\n상태·응답 그대로]
    c -- "처음" --> work[처리 + 응답 outbox]
    c -- "영구 오류" --> dlt[(토픽.DLT)]
```

- **Outbox** ([ADR 0004](adr/0004-debezium-outbox-relay.md)): 스키마가 Debezium Outbox Event Router 와 호환이고 "넣고 지운다". 스케줄러는 send ack 를 기다린 뒤 지운다. `kafkaTemplate.send()` 를 비즈니스 코드에서 직접 부르지 않는다
- **멱등 두 겹** ([ADR 0006](adr/0006-idempotent-consumer.md))
  - 같은 메시지의 재전달: 헤더 `id` 를 `processed_message` 에 비즈니스 처리와 같은 트랜잭션에서 넣고, 이미 있으면 건너뛴다
  - 내용이 같은 다른 메시지(재요청): 주문별 기록(`order_id` 유니크)으로 상태는 그대로 두고 처음 결과를 다시 응답한다
  - 주문 API 는 `Idempotency-Key` 로 같은 요청을 주문 하나로 만든다
- **실패** ([ADR 0012](adr/0012-retry-in-place-and-dlt.md)): 일시 오류(DB 장애 등)는 제자리에서 계속 재시도하고, 본문·헤더 이상처럼 다시 해도 같은 오류는 `<토픽>.DLT` 에 원본을 보존한다. 지연 retry 토픽은 같은 주문의 순서를 깨므로 쓰지 않는다
- 멱등 기록은 보존 기간(processed_message 30일, Idempotency-Key 7일)이 지나면 정리한다

## 6. 인증

```mermaid
sequenceDiagram
    participant B as 브라우저 (SPA)
    participant G as gateway (BFF)
    participant A as auth-service (SAS)
    participant S as 서비스

    B->>G: GET /api/... (세션 없음)
    G-->>B: 401
    B->>G: /oauth2/authorization/auto?return_to=...
    G-->>B: SAS 인가 요청으로 (PKCE, state)
    B->>A: 로그인 화면(auth SPA) → 폼 POST
    A-->>B: code 와 함께 Gateway 로
    B->>G: /login/oauth2/code/...
    G->>A: code → access·refresh token
    G-->>B: 세션 쿠키 GW_SESSION (httpOnly, 토큰은 서버에만)
    B->>G: GET /api/... (세션 쿠키, 상태 변경은 CSRF 헤더)
    G->>S: Authorization: Bearer (JWT 릴레이)
    S->>S: JWT 재검증(JWKS), sub 로 소유권 검사
```

- 화면은 토큰을 모른다. access·refresh token 은 Gateway 세션(Redis)에만 있다 ([ADR 0017](adr/0017-auth-sas-gateway-bff-spa.md), [인증 재구성 설계](auth-sas-bff-design.md)) refresh token 은 갱신마다 바뀌고(옛 토큰이 오면 SAS 가 그 로그인을 끊음), 같은 세션의 동시 갱신은 Gateway 가 Redis 잠금으로 하나로 묶는다 ([ADR 0031](adr/0031-refresh-token-rotation.md))
- 서비스는 Gateway 를 믿지 않고 JWT 를 다시 검증한다. 사용자 id 는 토큰 `sub` 만 쓰고, 리소스마다 소유자를 비교한다(남의 주문은 404) ([ADR 0008](adr/0008-auth-self-issued-jwt.md))
- 가입하면 `auth.events`(`UserRegistered`)로 point-service 가 포인트 계정을 만들고, coupon-service 가 신규가입 쿠폰을 준다 ([ADR 0057](adr/0057-signup-coupon.md))
- 메시지에는 토큰·비밀값을 싣지 않고 식별자만 싣는다

## 7. 상품 · 검색 · 이미지

```mermaid
flowchart LR
    admin[관리자 화면] -- "등록·수정·이미지 업로드" --> gw[gateway]
    gw --> product[product-service]
    product --> pdb[(product_db\nproducts · categories · 관리 이력)]
    product -- "이미지 먼저 저장" --> rustfs[(RustFS\n비공개 버킷)]
    pdb -. "Debezium 테이블 CDC" .-> k{{product.cdc.products}}
    k --> search[search-service]
    search -- "외부 버전 = LSN" --> es[(Elasticsearch)]
    web[사용자 화면] -- "/api/search" --> gw
    web -- "/api/products/{id}/images/{파일}" --> gw
```

- 상품·가격의 주인은 product-service 다. 메시지를 내지 않고, products 테이블을 Debezium 이 검색용으로 복제한다 ([ADR 0010](adr/0010-product-search-cqrs-table-cdc.md))
- search-service 는 CDC 의 LSN 을 Elasticsearch 외부 버전으로 써서 늦게 온 옛 변경을 무시하고 중복을 흡수한다. ES 가 멈추면 검색만 503 이고, 재개 후 따라잡는다
- 대표 이미지는 저장소(RustFS)에 먼저 올린 뒤 DB 에 key 를 저장한다. DB 가 실패하면 상품은 그대로고 안 쓰는 파일만 남는다. 읽기는 product-service 가 대신 읽어 주고 버킷은 비공개다 ([ADR 0021](adr/0021-product-catalog-images.md))
- 재고는 inventory-service 가 따로 가진다. 새 상품은 관리자가 입고해야 주문할 수 있다 ([ADR 0019](adr/0019-admin-stock-adjustment.md))

## 8. 서비스 내부 구조

```
<feature>/domain/                    애그리거트·값 객체·도메인 규칙 (Spring·JPA·Kafka 의존 없음)
<feature>/application/port/in/       유스케이스 인터페이스 + Command/Query
<feature>/application/port/out/      저장·메시지 발행 포트
<feature>/application/service/       유스케이스 구현, @Transactional
<feature>/adapter/in/web/            컨트롤러
<feature>/adapter/in/messaging/      @KafkaListener → port.in
<feature>/adapter/out/persistence/   JPA 엔티티·리포지토리 (도메인과 분리해 매핑)
<feature>/adapter/out/messaging/     outbox 저장
```

- 헥사고날 + DDD. 의존 방향 `adapter → application → domain` 은 ArchUnit(`HexagonalArchitectureTest`)이 검사한다 ([ADR 0002](adr/0002-persistence-domain-jpa-separation.md))
- 애그리거트마다 리포지토리 하나, 다른 애그리거트는 id 로만 참조. 값 객체는 서비스마다 따로 둔다 ([ADR 0015](adr/0015-context-map-and-glossary.md): 컨텍스트 맵·용어집)
- notification-service 처럼 로직이 거의 없는 서비스는 단순 구조

## 9. 관측성

- **trace**: outbox 행에 넣는 순간의 `traceparent` 를 relay 가 Kafka 헤더로 옮기고, 리스너가 그 문맥을 이어서 주문 한 건이 서비스를 몇 개 지나도 trace 하나다. 문맥 없이 도는 주기 작업(단계 타임아웃 재전송, 결제 보정)은 Saga·결제 행에 저장한 마지막 trace 문맥을 이어 처리해 같은 trace 에 남는다 ([ADR 0022](adr/0022-saga-trace-continuity.md))
- **만드는 것**: 메트릭은 Micrometer(`/actuator/prometheus`), trace·로그는 서비스에 붙인 OpenTelemetry Java agent(Spring MVC·WebFlux·Kafka·JDBC·Redis·HTTP 클라이언트 span). 앱은 `opentelemetry-api` 만 쓰고 relay 는 저장한 문맥을 현재로 두고 보낸다 ([ADR 0029](adr/0029-opentelemetry-java-agent.md))
- **수집**: agent → OTLP → Grafana Alloy → Tempo(trace)·Loki(로그), Alloy 가 긁은 메트릭 → Prometheus → Grafana. 요청·메시지 없이 시작한 trace(주기 작업의 SQL)는 Alloy 가 버린다
- **경보**: 결제 결과 모름·환불 대기, 멈춘 Saga·보상, consumer lag, DLT 유입, replication slot 적체, 수집기 중단 → Alertmanager → Discord
- 자세한 것은 [ADR 0013](adr/0013-observability.md)

## 10. 실행 환경

| 환경 | 구성 | 문서 |
|---|---|---|
| 로컬 개발 | `infra/docker-compose.yml`(Postgres·Kafka·Connect·Redis·Elasticsearch·RustFS·관측성) + 서비스 `bootRun` + `pnpm dev:*` | [README](../README.md) |
| 로컬 전체 | 위 + `infra/docker-compose.app.yml`: 앞단 Caddy(:80) 하나로 화면·Gateway·SAS 를 호스트나 경로로 나눔 | [README](../README.md) |
| k8s | Helm 차트 하나, Strimzi Kafka·KafkaConnect(Debezium), ArgoCD app-of-apps, Gateway API edge(화면·Gateway·SAS 경로만 공개, 나머지 서비스는 클러스터 안). CI 는 PR 마다 kind 에 배포해 스모크 | [ADR 0014](adr/0014-k8s-deployment.md), [deploy/README.md](../deploy/README.md), [deployment-environments.md](deployment-environments.md), [k8s-operations.md](k8s-operations.md) |

CI·배포 워크플로는 [ci-cd.md](ci-cd.md).

## 11. 더 읽을 곳

- 왜 이 규모에 서비스를 나눴나: [ADR 0000](adr/0000-why-msa.md), 전체 배경: [브리프](commerce-msa-portfolio-brief.md)
- 각 동작이 실제로 되는지: [시나리오](scenarios/) 0~20 (README 의 시나리오 표)
- Kafka·Debezium 전달 경로 자세히: [kafka-debezium.md](kafka-debezium.md), 주문 Saga 의 커맨드·응답 흐름 자세히: [saga-orchestration-kafka.md](saga-orchestration-kafka.md)
- 코드·리뷰 규칙: [AGENTS.md](../AGENTS.md)
- 진행 기록: [PROGRESS](PROGRESS.md)
