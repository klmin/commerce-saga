# ADR 0045. 환불 결과는 결제 서비스가 `payment.events` 로 알리고, 주문은 그것으로 "환불 처리 중·완료·실패"를 보인다. PG 가 영구 거절한 환불은 재시도를 멈추고 운영자에게 넘긴다

- 상태: 채택 (2026-12-23, 제안 2026-12-22)
- 날짜: 2026-12-22
- 잇는 것: [PROGRESS 4-12절](../PROGRESS.md) "후속 31 환불 상태"

## 배경

주문 취소는 Saga 보상으로 처리한다. 결제 단계 보상은 결제 서비스가 **취소 요청을 기록하자마자 응답**하고, PG 환불은 보정 스케줄러가 트랜잭션 밖에서 한다(ADR 0007, 0024).

```
주문 취소 → CancelPayment / RefundPaymentPartially
              │ payment: 취소 요청 기록 + 응답(outbox) ── 한 트랜잭션
              ▼
           Saga: 포인트 → 쿠폰 → 재고 → 주문 CANCELLED (또는 취소 건 COMPLETED)

           (따로) 보정 스케줄러: PG 환불 → 성공하면 결제 REFUNDED / 부분 환불 REFUNDED
                                   실패하면 다음 주기에 같은 멱등 키로 다시
```

- 보상이 PG 장애에 막히지 않는다. 토스가 잠깐 죽어도 재고·포인트·쿠폰은 바로 돌아간다
- 하지만 2026-12-22 토스 테스트 결제(시나리오 29)에서 두 가지 문제를 확인했다
  1. **주문 상태가 실제 돈 상태와 다르다.** 주문은 "취소됨"인데 PG 환불이 끝났는지는 결제 DB 에만 있다. 사용자도 운영자도 주문만 보면 모른다. 실무에서 흔한 흐름은 "취소 요청 → 환불 처리 중 → 환불(취소) 완료"다
  2. **PG 가 환불을 영구 거절하면 끝이 없다.** `TossPaymentGateway.cancel` 은 모든 실패를 `IllegalStateException` 으로 던지고 스케줄러는 무한히 다시 부른다. 취소 불가 상태 같은 4xx 는 몇 번을 다시 보내도 같다
- 오래 걸리는 환불 경보(`PaymentRefundPending`, critical)는 있지만 **통째 취소만** 센다. 부분 환불(`payment_refunds` 의 `REQUESTED`)은 빠져 있다

## 결정

### 1. Saga 는 그대로 두고, 환불 결과는 이벤트로 알린다 (사용자 결정 2026-12-22: 주문 상태가 실제 환불 결과를 따라가게)

- 결제 단계 보상 응답은 지금처럼 바로 한다. 재고·포인트·쿠폰 복구를 PG 결과에 묶지 않는다
- 결제 서비스가 환불의 시작·완료·실패를 **새 토픽 `payment.events`** 에 발행한다. 키는 orderId, outbox 로 상태 변경과 한 트랜잭션

| 이벤트 | 발행 시점 | 필드 |
|---|---|---|
| `RefundStarted` | 환불이 필요해진 순간: 승인된 결제에 통째 취소 요청이 옴, 취소 요청 뒤 늦은 승인이 확인됨, 부분 환불을 기록함, 운영자가 실패한 환불을 다시 시도함 | `orderId`, `cancellationId`, `amount` |
| `RefundCompleted` | PG 환불 성공(`ALREADY_CANCELED` 포함) | `orderId`, `cancellationId`, `amount` |
| `RefundFailed` | PG 가 영구 거절(3절) | `orderId`, `cancellationId`, `amount`, `reason` |

- `cancellationId` 는 부분 취소·반품의 취소 건 id 이고, 통째 취소(결제 전체 환불)면 `null` 이다
- 기존 응답 `PaymentCancelled`·`PaymentPartiallyRefunded` 의 의미("요청을 받아 기록함")는 바꾸지 않는다(ADR 0005)
- 환불할 돈이 없으면(결제 전 취소, 거절된 결제) 이벤트도 없다. "환불 없음"은 이벤트가 없는 것으로 나타난다

### 2. 주문 서비스는 환불 읽기 모델을 둔다

- 환불 상태는 결제 서비스의 사실이다. 주문 애그리거트에 넣지 않고 **읽기 모델 `order_refunds`** 에 둔다(AGENTS.md: 다른 서비스 데이터는 이벤트로 받아 자기 DB 에)
  - 키: `(order_id, cancellation_id)`. 통째 환불은 `cancellation_id` 자리에 주문 id 를 넣어 키를 하나로 만든다
  - 열: 금액, 상태 `PENDING`·`REFUNDED`·`FAILED`, 실패 사유, 갱신 시각
  - 전이: `RefundStarted` → `PENDING`, `RefundCompleted` → `REFUNDED`, `RefundFailed` → `FAILED`. `REFUNDED` 는 끝이라 뒤에 온 것은 무시한다. `FAILED` 뒤 `RefundStarted`(운영자 재시도)는 `PENDING` 으로 돌아간다
  - 같은 키의 이벤트는 같은 파티션이라 순서대로 온다. 같은 메시지 재전달은 `processed_message` 로 거른다
- 주문 조회 응답에 환불 목록을 싣는다. 취소 건에는 그 취소 건의 환불 상태를 붙인다
- 화면 표시
  - 환불 처리 중: "환불 처리 중"
  - 환불 완료: "환불 완료 (카드사에 따라 영업일 3~7일 뒤 반영)"
  - 환불 실패: "환불이 지연되고 있어요. 확인 후 처리해 드릴게요"
- 주문 상태(`CANCELLED`)와 취소 건 상태(`COMPLETED`)는 지금 뜻 그대로 "Saga 보상이 끝남"이다. 돈의 상태는 환불 상태가 따로 말한다

### 3. PG 영구 거절은 재시도를 멈추고 운영자에게 넘긴다

- 토스 취소 응답을 승인처럼 나눈다
  - 2xx, `ALREADY_CANCELED_PAYMENT` → 성공
  - 타임아웃·연결 실패·5xx·429·본문을 읽지 못함·일시 오류 코드 → 지금처럼 다음 주기에 다시
  - 그 밖의 4xx(취소 불가 상태·금액 초과 등) → **영구 거절**
- 영구 거절이면 결제를 `REFUND_FAILED`(통째 환불) 또는 부분 환불을 `FAILED` 로 두고 `RefundFailed` 를 발행한다. 보정 스케줄러는 더 부르지 않는다
- 경보 `PaymentRefundFailed`(critical): 실패한 환불이 하나라도 있으면
- 운영자 재시도 API(관리자): 키 설정 오류처럼 고칠 수 있는 원인이면, 고친 뒤 실패한 환불을 다시 대기로 돌린다 → `RefundStarted` 발행 → 스케줄러가 다시 시도
- 기존 경보 `PaymentRefundPending` 에 부분 환불(`payment_refunds` 의 `REQUESTED`)도 센다

## 고려한 다른 안

- **Saga 가 PG 환불을 기다린다**(결제 보상 응답을 PG 성공 뒤로): 주문 상태 하나로 돈의 상태까지 말할 수 있다. 하지만 보상 순서가 결제 → 포인트 → 쿠폰 → 재고라 PG 가 느리거나 죽으면 재고·포인트까지 묶인다. 늦은 승인 자동 환불(ADR 0007)은 Saga 가 이미 끝난 뒤라 어차피 따로 알려야 한다. 버림
- **주문 상태에 `REFUND_PENDING` 을 더한다**: 통째 취소만 표현되고 부분 취소(취소 건 여러 개)는 따로 필요하다. 주문 상태가 결제 서비스의 사실을 들고 있게 된다. 버림
- **주문 서비스가 결제 서비스에 환불 상태를 동기로 묻는다**: 조회마다 서비스 간 호출이 생기고 결제 서비스 장애가 주문 조회로 번진다. 버림
- **영구 거절도 계속 다시 시도**(지금): 경보로 사람이 보긴 하지만, 같은 요청을 끝없이 보내고 상태로는 "처리 중"과 "안 됨"이 구분되지 않는다. 버림

## 남는 한계

- 환불 실패를 사람이 처리하는 방법은 재시도 API 하나뿐이다. PG 밖에서 환불(계좌 이체 등)하고 "완료"로 표시하는 기능은 없다
- 환불 완료 알림(메일·푸시)은 보내지 않는다. notification-service 가 `payment.events` 를 구독하면 붙일 수 있다
- 이벤트 이전에 끝난 환불(이 ADR 적용 전 취소)은 읽기 모델에 없어 "환불 정보 없음"으로 보인다. 옮기지 않는다

## 구현 메모

- 45-1 계약·결제 서비스: `payment.events` 토픽(compose·Helm·CI·EC2 토픽 목록), `RefundStarted`·`RefundCompleted`·`RefundFailed`, 발행 지점, 토스 취소 오류 분류, `REFUND_FAILED`·`FAILED`, 경보 두 개, 관리자 재시도 API, 가짜 PG 에 "환불 거절" 장애 주입
  - 재시도 API: `POST /admin/payments/{orderId}/refunds/retry`(주문의 실패한 환불 전체·부분 모두), 장애 주입: `PUT /admin/payment-faults` 의 `rejectRefund`
  - PG 멱등 키는 운영자 재시도마다 다르게(`<id>-<횟수>`) 보낸다. 같은 키면 PG 가 처음 거절을 그대로 돌려줄 수 있다. 횟수는 거절을 적을 때도 비교해, 재시도 전에 보낸 요청의 늦은 거절이 새 시도를 멈추지 않는다
- 45-2 주문 서비스: `order_refunds` 읽기 모델, `payment.events` 리스너, 주문 조회 응답
- 45-3 web: 주문 상세·취소 내역에 환불 상태
- 45-4 시나리오: 가짜 PG 로 환불 거절 → 실패 표시 → 재시도 → 완료, EC2 토스로 취소 → 환불 완료 표시
