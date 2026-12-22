# 주문 Saga 오케스트레이션: Kafka 흐름 (무엇을 어떤 순서로 주고받나)

order-service 가 오케스트레이터로 재고, 포인트, 결제 서비스에 커맨드를 보내고 응답을 받아 주문을 끝내는 흐름을 정리한 문서다.

| 문서 | 다루는 것 |
|---|---|
| **이 문서** | Kafka 로 **무엇을 어떤 순서로** 주고받나: 주문 Saga 의 커맨드·응답, 보상, 타임아웃 |
| [kafka-debezium.md](kafka-debezium.md) | 메시지를 **어떻게** 실어 나르나: 보내는 쪽 outbox → Debezium(compose·EC2 는 스케줄러) → 토픽 → 받는 쪽 멱등·DLT |

이 문서는 "메시지가 토픽에 들어갔다"에서 시작한다. 그 메시지가 Debezium 으로 갔는지 스케줄러로 갔는지는 Saga 흐름에 영향이 없다.
- 결정의 근거는 ADR 에 있다: [0003](adr/0003-orchestration-for-main-saga.md) 오케스트레이션, [0007](adr/0007-saga-timeout.md) 타임아웃, [0020](adr/0020-order-cancellation.md) 주문 취소
- 코드: `services/order-service/.../order/domain/SagaState.java`

## 1. 누가 무엇을 주고받나

```mermaid
flowchart LR
  O["order-service<br/>오케스트레이터<br/>Saga 상태를 order_db 에 저장"]

  subgraph CMD["커맨드 (order → 각 서비스)"]
    ic["inventory.command<br/>ReserveStock · ReleaseStock · ReturnStock"]
    pc["point.command<br/>UsePoint · RefundPoint"]
    yc["payment.command<br/>Pay · CancelPayment · RefundPaymentPartially"]
  end

  subgraph REP["응답 (각 서비스 → order)"]
    ir["inventory.reply<br/>StockReserved · StockReservationFailed<br/>StockReleased · StockReturned"]
    pr["point.reply<br/>PointUsed · PointUseFailed · PointRefunded"]
    yr["payment.reply<br/>PaymentApproved · PaymentFailed<br/>PaymentCancelled · PaymentPartiallyRefunded"]
  end

  I["inventory-service"]
  P["point-service"]
  Y["payment-service<br/>가짜 PG · 서킷 브레이커"]
  N["notification-service"]
  oe["order.events<br/>OrderCompleted · OrderCancelled"]

  O --> ic --> I --> ir --> O
  O --> pc --> P --> pr --> O
  O --> yc --> Y --> yr --> O
  O --> oe
  oe -->|"OrderCompleted → 판매 확정"| I
  oe -->|"완료·취소 알림"| N
```

- 커맨드와 응답은 오케스트레이션이다. 다음 단계는 order-service 만 정한다
- 끝난 뒤의 후속 처리(판매 확정, 알림)는 `order.events` 를 구독하는 코레오그래피다
- 모든 메시지의 키는 `orderId` 다. 한 주문의 메시지는 같은 파티션으로 가서 순서대로 처리된다
- `RefundPaymentPartially` 와 `PaymentPartiallyRefunded` 는 부분 취소용 계약이다([ADR 0024](adr/0024-partial-cancellation-and-return.md)). 결제 쪽만 들어갔고, Saga 의 부분 취소 단계는 아직 들어가지 않았다

## 2. 정상 흐름

```mermaid
sequenceDiagram
    autonumber
    participant B as 브라우저
    participant G as gateway
    participant O as order-service
    participant K as Kafka
    participant I as inventory
    participant Pt as point
    participant Pay as payment
    participant N as notification

    B->>G: POST /api/orders (Idempotency-Key)
    G->>O: POST /orders (Bearer JWT)
    O->>O: product 가격 확인(동기 HTTP) 후 한 트랜잭션: 주문 PENDING + Saga RESERVING_STOCK + outbox ReserveStock
    O-->>B: 201 (PENDING, 화면은 상태를 조회)
    O->>K: inventory.command / ReserveStock
    K->>I: ReserveStock
    I->>K: inventory.reply / StockReserved
    K->>O: StockReserved → USING_POINT
    O->>K: point.command / UsePoint
    K->>Pt: UsePoint
    Pt->>K: point.reply / PointUsed
    K->>O: PointUsed → PAYING
    O->>K: payment.command / Pay
    K->>Pay: Pay (PG 호출은 트랜잭션 밖)
    Pay->>K: payment.reply / PaymentApproved
    K->>O: PaymentApproved → COMPLETED
    O->>K: order.events / OrderCompleted
    K->>I: 판매 확정
    K->>N: 완료 알림
```

## 3. 실패와 보상 (예: 결제 실패)

```mermaid
sequenceDiagram
    autonumber
    participant O as order-service
    participant K as Kafka
    participant I as inventory
    participant Pt as point
    participant Pay as payment

    O->>K: payment.command / Pay
    K->>Pay: Pay
    Pay->>K: payment.reply / PaymentFailed
    K->>O: PaymentFailed → REFUNDING_POINT
    O->>K: point.command / RefundPoint
    K->>Pt: RefundPoint
    Pt->>K: point.reply / PointRefunded
    K->>O: PointRefunded → RELEASING_STOCK
    O->>K: inventory.command / ReleaseStock
    K->>I: ReleaseStock
    I->>K: inventory.reply / StockReleased
    K->>O: StockReleased → CANCELLED
    O->>K: order.events / OrderCancelled
```

## 4. 상태 전이

```mermaid
stateDiagram-v2
    [*] --> RESERVING_STOCK: 주문 생성
    RESERVING_STOCK --> USING_POINT: StockReserved
    RESERVING_STOCK --> CANCELLED: StockReservationFailed
    USING_POINT --> AWAITING_PAYMENT: PointUsed
    AWAITING_PAYMENT --> PAYING: 결제 인증 (ADR 0043)
    AWAITING_PAYMENT --> REFUNDING_POINT: 결제 시간 지남·사용자 취소
    USING_POINT --> RELEASING_STOCK: PointUseFailed
    PAYING --> COMPLETED: PaymentApproved
    PAYING --> REFUNDING_POINT: PaymentFailed
    RESERVING_STOCK --> RELEASING_STOCK: 응답 없음 (재전송 한도 초과)
    USING_POINT --> REFUNDING_POINT: 응답 없음 (재전송 한도 초과)
    PAYING --> CANCELLING_PAYMENT: 응답 없음 (재전송 한도 초과)
    CANCELLING_PAYMENT --> REFUNDING_POINT: PaymentCancelled
    REFUNDING_POINT --> RELEASING_STOCK: PointRefunded
    RELEASING_STOCK --> CANCELLED: StockReleased
    COMPLETED --> CANCELLING_PAYMENT: 완료 후 취소 (ADR 0020)
    REFUNDING_POINT --> RETURNING_STOCK: PointRefunded (완료 후 취소면)
    RETURNING_STOCK --> CANCELLED: StockReturned
    COMPLETED --> [*]
    CANCELLED --> [*]
```

그림에서 줄인 부분:
- 포인트를 쓰지 않으면 `USING_POINT` 를, 결제 금액이 0 이면 `AWAITING_PAYMENT`·`PAYING` 을 건너뛴다
- `AWAITING_PAYMENT` 는 사용자가 결제창에서 인증하기를 기다린다(보낸 커맨드 없음). 화면이 `POST /orders/{id}/payment` 로 결제 인증 키·금액을 보내면 `Pay` 를 보낸다. `saga.timeout.awaiting-payment`(기본 10분) 동안 오지 않거나 사용자가 취소하면 결제 취소 없이 역순 보상한다(`PAYMENT_WAIT_EXPIRED`, [ADR 0043](adr/0043-toss-payments-test-integration.md))
- 포인트를 차감하지 않았으면 보상에서 `REFUNDING_POINT` 를 건너뛴다
- 완료 후 취소는 `COMPLETED → CANCELLING_PAYMENT → REFUNDING_POINT → RETURNING_STOCK → CANCELLED` 순서다. 팔린 재고는 해제(`ReleaseStock`)가 아니라 반환(`ReturnStock`)이다
- 진행 중 취소 요청은 상태를 바로 바꾸지 않는다. 다음 정방향 성공 응답(`StockReserved`·`PointUsed`·`PaymentApproved`)이 오면 다음 단계 대신 보상으로 간다(`PaymentApproved` 면 `CANCELLING_PAYMENT`)
- 타임아웃으로 포기할 때는 앞 단계가 반영됐는지 모르므로 반영됐다고 보고 보상한다. 재고 예약을 포기하면 `RELEASING_STOCK`, 포인트 차감을 포기하면 `REFUNDING_POINT` 로 간다. 보상 커맨드는 앞 단계가 없었어도 안전하다

## 5. 텍스트로 보면

```
[정방향]
주문 API (POST /orders, Idempotency-Key)
 ├ product 가격 동기 확인 (다르면 409, product 가 멈추면 503)
 └ 한 트랜잭션: 주문 PENDING + Saga RESERVING_STOCK + outbox(ReserveStock)
RESERVING_STOCK  --inventory.command/ReserveStock-->  inventory
                 <--inventory.reply/StockReserved--    → USING_POINT   (포인트 0 이면 건너뜀)
USING_POINT      --point.command/UsePoint-->          point
                 <--point.reply/PointUsed--           → PAYING        (결제 금액 0 이면 건너뜀)
PAYING           --payment.command/Pay-->              payment (PG 호출은 트랜잭션 밖)
                 <--payment.reply/PaymentApproved--   → COMPLETED
COMPLETED        --order.events/OrderCompleted-->     inventory(판매 확정) · notification(알림)

[보상: 정방향의 역순]
재고 예약 실패    StockReservationFailed → CANCELLED (보상할 것 없음)
포인트 차감 실패  PointUseFailed         → RELEASING_STOCK → CANCELLED
결제 실패         PaymentFailed          → REFUNDING_POINT → RELEASING_STOCK → CANCELLED
  REFUNDING_POINT  --point.command/RefundPoint-->      <--PointRefunded--
  RELEASING_STOCK  --inventory.command/ReleaseStock--> <--StockReleased--
CANCELLED        --order.events/OrderCancelled-->     notification

[응답이 없을 때 (ADR 0007)]
타임아웃 스캔이 5초마다 돈다. 한 단계에서 30초 동안 응답이 없으면 같은 커맨드를 다시 보낸다
 재고 예약: 3번 다시 보내도 응답이 없으면 포기 → RELEASING_STOCK (예약됐다고 보고 해제)
 포인트 차감: 3번 다시 보내도 응답이 없으면 포기 → REFUNDING_POINT (차감됐다고 보고 환불) → RELEASING_STOCK
 결제: 10번까지 다시 보낸다(결제 서비스는 기록된 결과를 다시 응답). 넘으면 CANCELLING_PAYMENT(결제 취소)부터 보상
       포기한 뒤 늦게 승인된 결제는 payment 가 자동 환불한다. 결제 결과는 PG 조회로 확정한다
 보상 단계는 포기하지 않는다 (끝날 때까지 다시 보낸다)

[사용자 취소 (ADR 0020)]
진행 중 취소: 요청만 기록하고, 다음 정방향 성공 응답이 오면 다음 단계 대신 보상으로 돌린다
             StockReserved → RELEASING_STOCK / PointUsed → REFUNDING_POINT / PaymentApproved → CANCELLING_PAYMENT
             실패 응답이 먼저 오면 원래 실패 보상대로 간다
완료 후 취소: COMPLETED → CANCELLING_PAYMENT → REFUNDING_POINT → RETURNING_STOCK → CANCELLED

[지켜지는 것]
 - 상태 변경과 다음 커맨드는 한 트랜잭션 (outbox). 메시지만 나가거나 상태만 바뀌는 일이 없다
 - 지금 단계에서 기다리는 응답이 아니면 무시한다. 늦게 온 응답으로 상태가 되돌아가지 않는다
 - 같은 메시지 재전달은 processed_message 로 건너뛰고, 같은 내용의 재요청은 처음 결과를 다시 응답한다
 - 보상 커맨드는 여러 번 와도, 앞 단계가 없었어도 안전하고 늘 같은 응답을 보낸다
 - 한 주문의 메시지는 키(orderId)가 같아 같은 파티션에서 순서대로 처리된다
```

## 6. 설정값

`services/order-service/src/main/resources/application.yml`

| 설정 | 기본값 | 뜻 |
|---|---|---|
| `saga.timeout.scan-interval` | 5s | 멈춘 Saga 를 찾는 주기 |
| `saga.timeout.step-timeout` | 30s | 한 단계에서 응답을 기다리는 시간. 넘으면 같은 커맨드를 다시 보낸다 |
| `saga.timeout.max-resends` | 3 | 재고 예약·포인트 차감 재전송 한도. 넘으면 역순 보상 |
| `saga.timeout.max-payment-resends` | 10 | 결제 재전송 한도. 넘으면 결제 취소부터 보상 |
| `idempotency.cleanup.processed-message-retention` | 30d | 멱등 기록 보존. 토픽 보존(7일)과 DLT 재처리 기간보다 길게 |
| `idempotency.cleanup.idempotency-key-retention` | 7d | 주문 API `Idempotency-Key` 보존 |

실제로 되는지는 시나리오에 있다: [0 기본 흐름](scenarios/00-basic-flow.md), [1 결제 실패 보상](scenarios/01-payment-failure-compensation.md), [2 결제 타임아웃](scenarios/02-payment-timeout.md), [3 중복 전달](scenarios/03-duplicate-delivery.md), [20 주문 취소](scenarios/20-order-cancel.md).
