# 시나리오 30. 환불 상태: PG 가 환불을 거절해도 취소는 끝나고, 주문에는 "환불 지연"이 남고, 재시도하면 "환불 완료"가 된다

주문이 "취소됨"이어도 돈이 돌아갔는지는 따로 봐야 한다. 결제 서비스가 환불의 시작·완료·실패를 `payment.events` 로 알리고, 주문 조회가 그 상태를 보여 주는지 확인한다. 설계는 [ADR 0045](../adr/0045-refund-status-events.md).

## 흐름

```
취소 요청 → Saga 보상(결제 → 포인트 → 재고) → 주문 CANCELLED        (PG 결과를 기다리지 않는다)
                 │
                 └ payment: 환불 기록 ─ RefundStarted ──────────────→ order_refunds PENDING
                   보정 스케줄러 → PG 환불
                      ├ 성공      ─ RefundCompleted ────────────────→ REFUNDED
                      └ 영구 거절 ─ RefundFailed, 재시도 멈춤·경보 ──→ FAILED
                                      관리자 재시도 ─ RefundStarted ─→ PENDING → …
```

## 재현

1. 인프라와 네 서비스(inventory, point, payment, order)를 띄운다 (시나리오 0 과 같음). 환불은 결제 보정 주기(`PAYMENT_RECONCILE_INTERVAL`, 기본 10초)에 나가므로 1초로 줄이면 빨리 끝난다
2. `scripts/smoke-refund-status.sh` (사용자 2, 시드 상품 mouse)

환불 거절은 가짜 PG 의 장애 주입(`PUT /admin/payment-faults` 의 `rejectRefund: true`)으로 만든다. CI `e2e` 가 두 relay 모드(scheduler·debezium)에서 시나리오 20 다음에 돈다.

## 기대 결과

| 단계 | 기대 |
|---|---|
| 30a | 환불 거절 중 완료된 주문(포인트 300)을 취소 → 주문 `CANCELLED`, 포인트·가용 재고는 주문 전과 같다. 환불만 `FAILED`(주문의 `refunds` 와 취소 건의 `refundStatus`). 거절이 이어지는 중 관리자가 재시도하면(`retried: 1`) 다시 `FAILED` |
| 30b | 일반 사용자의 재시도는 `403` 이고 환불은 `FAILED` 그대로. 거절을 풀고 관리자가 재시도하면 `REFUNDED`. 끝난 환불을 다시 시도하면 `retried: 0`, 주문은 `CANCELLED` 그대로 |
| 30c | 결제 중 취소(PG 지연 2초) → 승인된 결제를 통째로 환불. 취소 건이 없으므로 `cancellationId: null`, 금액은 결제 금액 전부, `REFUNDED` |

테스트로도 확인한다.

- payment-service: 영구 거절과 일시 오류의 구분, 재시도마다 다른 멱등 키, 이벤트와 상태 변경이 한 트랜잭션
- order-service `OrderRefundIntegrationTest`·`PaymentEventsListenerTest`: 중복·늦은 이벤트가 `REFUNDED` 를 되돌리지 않음, 본인 주문만 조회
- web: 상태별 문구, 환불이 끝날 때까지 갱신, 지연은 기다리지 않고 안내

## 결과

- 로컬(2026-12-23, scheduler relay, 보정 주기 1초): 30a·30b·30c 통과, 약 9초
- CI `e2e`(두 relay 모드) 결과는 PR 에 남긴다
- EC2 토스 테스트 결제(2026-12-23): 완료된 주문(25,000원)을 화면에서 취소 → 취소·반품 내역에 "환불 완료" 표시를 확인했다
