# 시나리오 21. 부분 취소·반품: 완료된 주문의 줄 단위 취소, 현금 먼저 환불, 완료 후 7일

완료된 주문에서 상품을 골라 취소하면 그 줄만큼 현금·포인트·재고가 정방향의 역순으로 정확히 한 번 되돌아가고, 나눠 취소해 마지막 줄까지 취소되면 주문이 취소되는지 확인한다. 설계는 [ADR 0024](../adr/0024-partial-cancellation-and-return.md). 전체 취소는 [시나리오 20](20-order-cancel.md).

## 설계

| 항목 | 결정 |
|---|---|
| API | `POST /orders/{orderId}/cancellations` 본문 `{"productIds":[...], "reason":"..."}` (Gateway `/api/orders/{id}/cancellations`). 접수되면 `202 {cancellationId, order}`. 본인 주문만, 남의 주문·없는 주문은 `404`(IDOR) |
| 오류 | `400`: 빈 목록·중복·주문에 없는 상품. `409`(Problem Details `code`): `NOT_COMPLETED`(완료되지 않은 주문, 진행 중이면 전체 취소 API), `RETURN_WINDOW_EXPIRED`(완료 후 7일 지남), `ALREADY_CANCELLED`(이미 취소된 줄), `CANCELLATION_IN_PROGRESS`(진행 중인 다른 취소 건) |
| 같은 요청 | 진행 중인 취소 건과 상품이 같으면 같은 `cancellationId` 로 `202`. 커맨드는 다시 보내지 않는다 |
| 전체 취소 | 기존 `POST /orders/{id}/cancel` 은 완료된 주문이면 "남은 줄 전부"의 취소 건을 만든다(기한 적용). 같은 전체 취소가 진행 중이면 `202`, 다른 부분 취소가 진행 중이면 `409`. 진행 중 주문은 ADR 0020 그대로 |
| 취소 건 | `order_cancellations`(order V11): id(UUIDv7, 메시지에 실림)·환불 현금·환불 포인트·사유·상태(`REQUESTED` → `COMPLETED`)·시각. 줄에는 `order_lines.cancellation_id` |
| 금액 | 현금 먼저: 현금 = min(취소 금액, 결제 금액 − 앞서 돌려준 현금), 포인트 = 나머지. 요청 때 정해 저장하고 커맨드에 그대로 싣는다. 모든 줄을 취소하면 합이 결제 금액·사용 포인트와 같다 |
| Saga | `COMPLETED → PARTIAL_REFUNDING_PAYMENT → PARTIAL_REFUNDING_POINT → PARTIAL_RETURNING_STOCK → COMPLETED`(남은 줄 있음) / `CANCELLED`(모든 줄 취소). 현금 0 이면 결제, 포인트 0 이면 포인트 단계를 건너뛴다. Saga 는 처리 중인 취소 건(`current_cancellation_id`·금액)을 가진다 |
| 늦은 응답 | 응답의 `cancellationId` 가 지금 취소 건과 다르면(늦게 온 앞 취소의 응답) 또는 없으면 무시한다. 리스너는 `cancellationId` 가 없는 부분 취소 응답을 DLT 로 보낸다 |
| 기한 | 완료 시각(`orders.completed_at`, V11 에서 기존 완료 주문은 `updated_at` 으로 채움)부터 `order.cancel.return-window`(기본 `7d`). 조회 응답에 `returnableUntil` |
| 이벤트 | 부분 취소가 끝나면 `OrderPartiallyCancelled`. 마지막 줄까지 취소되면 `OrderCancelled(afterCompletion = true)` 만 낸다. notification 은 취소 건마다 알림 하나(notification V2, 유니크 `(order_id, type, cancellation_id)`) |
| 타임아웃 | 부분 취소 단계도 보상이라 포기하지 않고 같은 커맨드(같은 취소 건·금액)를 계속 다시 보낸다 |
| 조회 | 주문 응답에 줄마다 `cancelled`·`cancellationId`, 주문에 `cancellations`(상품·환불 금액·상태·시각)와 `completedAt`·`returnableUntil` (필드 추가만) |

## 기대 결과

| 단계 | 기대 |
|---|---|
| 21a | 완료된 주문(합계 3,000, 포인트 500, 결제 2,500)에서 1,000원 줄 취소 `202` → `RefundPaymentPartially(1,000)` → (포인트 0, 건너뜀) → `ReturnStockLines([그 상품])` → `OrderPartiallyCancelled`. 주문은 `COMPLETED`, 그 줄만 `cancelled`. 같은 요청을 다시 보내면 같은 `cancellationId`, 커맨드는 한 번 |
| 21b | 나머지 줄 전체 취소 → 남은 현금 1,500 + 포인트 500. 앞 취소 건의 늦은 `PaymentPartiallyRefunded` 는 무시되고 Saga 는 `PARTIAL_REFUNDING_PAYMENT` 그대로. 끝나면 주문 `CANCELLED`, `OrderCancelled(afterCompletion)` 하나, `OrderPartiallyCancelled` 는 첫 취소 건의 하나뿐. 환불 합 = 결제 2,500 / 포인트 500 |
| 21c | 완료 후 7일이 지나면 부분·전체 취소 모두 `409 RETURN_WINDOW_EXPIRED`, 아무 커맨드도 나가지 않는다. 정확히 7일째는 받는다 |
| 21d | 진행 중인 다른 취소가 있으면 `409 CANCELLATION_IN_PROGRESS`, 이미 취소된 줄 `409 ALREADY_CANCELLED`, 진행 중 주문 `409 NOT_COMPLETED`, 남의 주문 `404`, 주문에 없는 상품·중복·빈 목록 `400` |
| 21e | 부분 취소 단계에서 응답이 없으면 같은 커맨드를 계속 다시 보낸다 |

## 테스트

- `PartialCancelIntegrationTest`(Testcontainers Postgres·Kafka, 참여 서비스 역할은 테스트): 21a·21b. 취소 건·줄 표시·Saga 의 처리 중 취소 건이 DB 에 저장되고 다시 읽히는 것까지
- `PartialCancelServiceTest`: 21a~21e 와 ADR 0020 의 완료 후 취소가 이미 진행 중인 주문(전체 취소는 멱등, 부분 취소는 409)
- `OrderPartialCancelTest`: 현금 먼저 배분(두 번에 나눠 합이 정확히 맞음), 기한(완료 시각·옛 데이터는 `updated_at`), 충돌 코드, 같은 요청, 입력 검증, 마지막 취소 건 사유
- `OrderSagaPartialCancelTest`: 단계 건너뛰기(현금 0·포인트 0·둘 다 0), 다른 취소 건·id 없는 응답 무시, 끝난 뒤 응답 무시, `cancelsRest` → `CANCELLED`, 한 번에 하나, 타임아웃 재전송, 복원
- `CancelOrderServiceTest`: 완료 후 전체 취소가 부분 취소 경로(`RefundPaymentPartially` → `RefundPointPartially` → `ReturnStockLines` → `OrderCancelled(afterCompletion)`)로, 중복 요청에 커맨드 한 번
- `SagaReplyListenersTest`: 세 부분 취소 응답 → `cancellationId` 를 실은 응답 커맨드, `cancellationId` 없으면 재시도 불가(DLT)
- `OrderControllerTest`: `202`(취소 건·줄·기한), `400`·`404`·`409(code)`·`401`
- `PartialCancelMigrationTest`: V11 이 완료된 주문만 `completed_at` 을 채운다
- notification `OrderEventsListenerTest`·`NotificationIntegrationTest`: 취소 건마다 알림 하나, 같은 취소 건 재전달은 하나, `cancellationId` 없으면 DLT
- 참여 서비스 쪽(12-1, 12-2): payment·point 부분 환불, inventory 줄 단위 반환과 늦은 확정의 엇갈림

## 결과

`./gradlew :services:order-service:build :services:notification-service:build` 통과(Testcontainers 포함). 화면·e2e 는 12-4.
