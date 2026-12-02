# ADR 0024. 부분 취소·반품: 완료된 주문의 줄 단위 취소를 같은 Saga 의 "취소 건"으로, 현금부터 환불, 완료 후 7일

- 상태: 채택 (2026-12-02 후속 12 구현·시나리오 21·화면 e2e 완료, PR #163~#171)
- 날짜: 2026-12-02

## 배경

ADR 0020 으로 주문을 취소할 수 있게 됐지만, 주문 **전체**만 취소할 수 있고 완료 후에도 **기한 없이** 취소된다(PROGRESS 5절 한계).
여러 상품을 한 번에 주문한 사용자는 그중 하나만 돌려보내고 싶을 때가 많다.

지금 구조에서 확인한 것:

- 주문(`Order`)은 줄(`OrderLine` = 상품·수량·주문 시점 단가) 목록과 총액, 사용 포인트(`pointAmount`)를 가진다. 결제 금액 = 총액 − 포인트(`paidAmount`)
- 보상 커맨드는 모두 **주문 전체 단위**다
  - `CancelPayment(orderId, userId, amount)`: 결제를 통째로 취소·환불. `payments.order_id` 유니크, PG 포트는 `refund(orderId)`(전액)
  - `RefundPoint(orderId)`: 주문의 포인트 사용 기록(`point_usages`, 주문당 하나)을 통째로 되돌림
  - `ReturnStock(orderId)`: 주문의 예약(`stock_reservations`, 주문당 하나)을 통째로 `RETURNED`
- 응답도 orderId 만 싣는다. 한 주문에 취소가 여러 번 있으면, 늦게 온 앞 취소의 응답과 지금 취소의 응답을 구분할 수 없다
- 주문에 완료 시각이 따로 없다(`updated_at` 만)

## 결정

### 1. 범위: 완료된 주문의 줄 단위 취소(= 반품). 진행 중인 주문은 지금처럼 전체 취소만

- 취소 단위는 **주문 줄 통째로**다. 한 줄의 수량을 쪼개 취소하지 않는다(사용자 결정 2026-12-02: 보통 상품 단위로 통째로 환불한다)
- 부분 취소는 `COMPLETED` 주문에만 받는다. 진행 중 주문은 ADR 0020 그대로 전체 취소만 한다. 예약·차감·결제 금액이 단계 중간에 바뀌는 경우를 만들지 않는다
- 배송 단계가 없으므로 "완료 후 취소"와 "반품"을 따로 나누지 않는다. 화면 문구만 "취소·반품"이다
- 한 주문에 여러 번 나눠 취소할 수 있다. 다만 **한 주문에 진행 중인 취소 건은 하나**다. 진행 중에 다른 취소를 요청하면 409(끝난 뒤 다시)

### 2. 완료 후 7일까지만 (기한)

- 완료 후 취소·반품(부분·전체 모두)은 **완료 시각부터 7일**까지만 받는다. 지나면 409. 기간은 설정값 `order.cancel.return-window`(기본 `7d`)
- 청약철회 기간(7일)에 맞춘 값이다. 진행 중 주문의 취소에는 기한이 없다(ADR 0020 그대로)
- 주문에 완료 시각 `completed_at` 을 더한다(order V11). 이미 완료된 주문은 `updated_at` 으로 채운다. 이미 완료 후 취소된 주문은 관계없다

### 3. 취소 건(`order_cancellations`)과 같은 Saga 의 부분 취소 단계

- 취소 요청마다 **취소 건**을 만든다: `id`(UUIDv7, 메시지에 실린다), `order_id`, 취소한 줄(상품 id 목록), 환불 금액(현금·포인트), 상태, 시각. 줄에는 어느 취소 건으로 취소됐는지(`cancellation_id`)를 남긴다
- 주문당 Saga 하나(ADR 0020 결정 1)를 유지한다. `COMPLETED` Saga 가 취소 건을 받으면 새 단계로 간다

```
COMPLETED -> PARTIAL_REFUNDING_PAYMENT -> PARTIAL_REFUNDING_POINT -> PARTIAL_RETURNING_STOCK
          -> COMPLETED (남은 줄이 있으면)  /  CANCELLED (모든 줄이 취소됐으면)
```

  - 현금 환불이 0 이면 결제 단계, 포인트 환불이 0 이면 포인트 단계를 건너뛴다. 순서는 정방향(재고 → 포인트 → 결제)의 역순이다
  - Saga 는 지금 처리 중인 취소 건 id(`current_cancellation_id`)를 가진다. **응답의 취소 건 id 가 다르면 무시한다**(늦게 온 앞 취소의 응답). 단계가 맞지 않는 응답도 지금처럼 무시한다
  - 타임아웃은 보상 단계 규칙 그대로다: 같은 커맨드를 계속 다시 보낸다(보상은 포기하지 않는다). 결제 환불의 "결과 모름"은 payment 가 조회로 확정한다(ADR 0007)
  - 타임라인(`order_saga_history`)에 취소 건 id 와 함께 남는다
- **완료 후 전체 취소도 이 경로를 쓴다**: 남은 줄 전부를 담은 취소 건이다. 마지막 줄까지 취소되면 주문은 `CANCELLED`, 사유는 첫 취소 건이 아니라 마지막 요청의 사유다. ADR 0020 의 `RETURNING_STOCK` 경로(`CancelPayment` → `RefundPoint` → `ReturnStock`)는 새 요청에서는 쓰지 않는다. 배포 중에 이미 그 단계에 있던 Saga 를 끝내도록 처리는 남긴다
- 취소 건 상태: `REQUESTED` → `COMPLETED`. 보상은 실패하지 않으므로 실패 상태는 없다

### 4. 환불 금액: 현금 먼저, 남으면 포인트

- 취소 줄의 금액(단가 × 수량 합)을 **결제(현금)에서 먼저** 환불한다. 이 주문에서 아직 환불하지 않은 결제 금액을 넘는 만큼만 포인트로 돌려준다
  - 현금 환불 = min(취소 금액, 결제 금액 − 지금까지 현금 환불 합)
  - 포인트 환불 = 취소 금액 − 현금 환불
- 사용자에게 유리하고 반올림이 없다. 모든 줄을 취소하면 현금·포인트 환불 합이 각각 결제 금액·사용 포인트와 정확히 같다(총액 = 줄 금액 합이므로)
- 금액은 요청을 받을 때 order 가 정해 취소 건에 저장하고, 커맨드에 그대로 싣는다. 참여 서비스는 다시 계산하지 않는다

### 5. 새 메시지 (필드 추가가 아니라 새 타입, ADR 0005)

기존 보상 커맨드는 "주문 전체를 되돌린다"는 의미라 금액·줄을 넣어 의미를 바꾸지 않고 새 타입을 만든다. 모두 `cancellationId` 를 싣고 응답도 돌려준다.

| 커맨드 (토픽) | 응답 (토픽) | 수신 서비스 처리 |
|---|---|---|
| `RefundPaymentPartially(orderId, cancellationId, amount)` (payment.command) | `PaymentPartiallyRefunded(orderId, cancellationId)` (payment.reply) | `payment_refunds`(`cancellation_id` 유니크)에 기록 + PG 부분 환불. 환불 합이 결제 금액을 넘으면 DLT(데이터 불일치) |
| `RefundPointPartially(orderId, cancellationId, amount)` (point.command) | `PointPartiallyRefunded(orderId, cancellationId)` (point.reply) | `point_refunds`(`cancellation_id` 유니크)에 기록 + 잔액 += amount. 환불 합이 사용 포인트를 넘으면 DLT |
| `ReturnStockLines(orderId, cancellationId, lines[productId])` (inventory.command) | `StockLinesReturned(orderId, cancellationId)` (inventory.reply) | 예약 줄마다 상태를 둔다. 아래 |

- 같은 취소 건이 다시 오면(`cancellation_id` 유니크) 상태를 바꾸지 않고 같은 응답을 보낸다(멱등, ADR 0006 의 "내용이 같은 다른 메시지"). 같은 메시지 재전달은 지금처럼 `processed_message` 로 거른다
- inventory 는 예약 줄(`stock_reservation_lines`)에 상태를 더한다(inventory V9). 취소 줄이
  - `CONFIRMED` 예약의 줄이면 가용 += 수량, 줄 `RETURNED`
  - 아직 `RESERVED`(늦은 `OrderCompleted`)면 예약을 풀고(reserved −= 수량, available += 수량) 줄 `RETURNED`. 뒤늦은 판매 확정은 `RETURNED` 가 아닌 줄만 확정한다
  - 이미 `RETURNED` 면 아무것도 하지 않는다. 항상 응답한다
  - 예약에 없는 상품이 오면 DLT(데이터 불일치)
  - 모든 줄이 `RETURNED` 가 되면 예약도 `RETURNED`. 옛 `ReturnStock` 은 `RETURNED` 가 아닌 줄만 되돌린다
- 재고 반환은 관리자 입고(ADR 0019)와 같은 행 락 안에서 더한다(ADR 0020 그대로, 예약 경로의 ADR 0023 과 관계없음)
- payment 의 PG 포트에 부분 환불 `refund(orderId, refundId, amount)` 를 더한다. 가짜 PG 는 거래별 환불 합을 저장한다. 타임아웃이면 `UNKNOWN` 으로 두고 조회로 확정한다(ADR 0007, 기존 환불과 같은 보정 스케줄러)
- 이벤트(`order.events`)
  - 부분 취소가 끝나면 새 이벤트 `OrderPartiallyCancelled(orderId, userId, cancellationId, productIds, refundAmount, refundPoint)`. 알림 "주문의 일부 상품이 취소되었습니다"
  - 마지막 줄까지 취소돼 주문이 `CANCELLED` 가 되면 지금처럼 `OrderCancelled(afterCompletion = true)` **만** 낸다(같은 일을 두 이벤트로 알리지 않는다)

### 6. API·권한

- `POST /orders/{orderId}/cancellations` 본문 `{ "productIds": [...], "reason": "..." }` → 202 `{ cancellationId }`
  - 본인 주문만, 남의 주문은 404(IDOR)
  - 400: 빈 목록, 주문에 없는 상품, 중복
  - 409: 완료되지 않은 주문(진행 중이면 기존 전체 취소 API), 기한 지남, 이미 취소된 줄, 진행 중인 취소 건 있음
  - 같은 요청을 다시 보내면(진행 중 취소 건과 줄이 같으면) 같은 `cancellationId` 로 202(멱등)
- 기존 `POST /orders/{orderId}/cancel`(전체)은 그대로 둔다. 완료된 주문이면 "남은 줄 전부"의 취소 건을 만든다(기한 적용)
- 주문 조회 응답에 줄마다 `cancelled`·`cancellationId`, 주문에 취소 건 목록(줄·환불 금액·상태)과 `returnableUntil` 을 더한다(필드 추가)

## 순서

| 단계 | 범위 |
|---|---|
| 12-0 | 이 ADR, PROGRESS 후속 표, README ADR 목록 |
| 12-1 | 계약 6개 + `OrderPartiallyCancelled`. payment 부분 환불(`payment_refunds`, PG 부분 환불·조회 보정). 통합 테스트 |
| 12-2 | point 부분 환불(`point_refunds`), inventory 줄 단위 반환(줄 상태, 늦은 확정과 엇갈림). 통합 테스트 |
| 12-3 | order: 완료 시각·기한, 취소 건·금액 배분, Saga 부분 취소 단계, API, notification. 시나리오 테스트(부분 → 나머지 전체, 늦은 응답, 중복 요청, 기한, 늦은 확정과 엇갈림), `docs/scenarios/` |
| 12-4 | 사용자 화면(주문 상세에서 상품 골라 취소·반품, 취소 건·환불 내역, 기한 표시), e2e |
| 12-5 | 마무리(PROGRESS·README, 태그) |

## 결과

- 사용자가 완료된 주문의 일부 상품만 돌려보낼 수 있고, 현금·포인트·재고가 그 줄만큼 역순으로 되돌아간다
- 완료 후 7일이 지나면 취소·반품할 수 없다(5절 "기한 없음" 한계가 풀린다)
- 한 주문의 취소는 한 번에 하나씩 처리된다. 연달아 누르면 두 번째는 409 로 끝난 뒤 다시 해야 한다
- 수량 일부 취소, 진행 중 주문의 부분 취소, 반품 검수(돌아온 재고를 바로 다시 판다)는 하지 않는다
- 결제·포인트·재고 서비스에 "전체" 보상과 "부분" 보상 두 경로가 함께 있다. 새 요청은 진행 중 취소(전체 보상)와 완료 후 취소(부분 경로)로 나뉜다
