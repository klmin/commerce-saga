# ADR 0022. 타임아웃 재전송·결제 보정도 주문의 trace 에 잇는다: Saga·결제 행에 마지막 trace 문맥 저장

- 상태: 채택
- 날짜: 2026-11-30

## 배경

ADR 0013 으로 주문 한 건이 서비스를 몇 개 지나도 trace 하나로 보인다. outbox 행에 넣는 순간의 `traceparent` 를 relay 가 Kafka 헤더로 옮기고, 받는 쪽 리스너가 그 문맥을 잇기 때문이다.

그런데 **문맥 없이 시작하는 주기 작업**이 넣은 메시지는 trace 가 끊긴다 (ADR 0013 "한계").

- 단계 타임아웃 재전송(`SagaTimeoutScheduler`): 응답이 없어 같은 커맨드를 다시 보내거나, 포기하고 보상을 시작한다
- 결제 보정(`PaymentReconcileScheduler`): PG 결과를 모르는(UNKNOWN) 결제를 PG 조회로 확정해 응답하고, 취소된 주문의 늦은 승인을 환불한다

이 둘은 정합성이 가장 흔들리는 순간이다(참여 서비스 장애, PG 타임아웃). 그런데 이 구간이 새 trace 로 떨어져 나가서, 정작 문제를 볼 때 주문 id 로 trace 여러 개를 찾아 시간순으로 맞춰야 했다.

## 결정

### Saga 행과 결제 행에 "마지막으로 바꾼 처리의 trace 문맥"을 저장한다

- order `order_sagas.traceparent`, payment `payments.traceparent` (W3C `traceparent`, null 허용. order V10, payment V8)
- 영속성 어댑터가 저장할 때 지금 span 의 문맥을 함께 쓴다. outbox 와 같은 `OutboxTraceContext` 로 꺼낸다
  - INSERT: 지금 문맥(주문 요청, `Pay` 리스너)
  - UPDATE: 지금 문맥이 **있을 때만** 바꾸고, 없으면 그대로 둔다
- 그래서 값은 늘 "이 행을 마지막으로 바꾼 처리"의 문맥이다
  - 응답 리스너: 원래 trace 의 리스너 span
  - 주문 취소 요청: 취소 요청의 trace (그 뒤 보상은 취소 trace 에 이어진다)
  - 타임아웃·보정: 아래의 이어 붙인 span

### 주기 작업은 그 문맥을 부모로 span 을 열고 처리한다

- 스케줄러가 대상 목록을 가져올 때 주문 id 와 함께 저장된 `traceparent` 를 받는다 (`StuckSagaResult`, `PendingPaymentResult`)
- 하나씩 처리할 때 `TraceContinuation` 이 그 문맥을 부모로 span(`saga timeout`, `payment reconcile`, 태그 `order.id`)을 열고, 그 span 을 현재 span 으로 둔 채 유스케이스를 부른다
- 그 안에서 넣는 outbox 행·로그·저장되는 Saga/결제 행이 모두 이 span 을 문맥으로 쓴다. 재전송 커맨드와 그 응답, 보정 뒤 응답과 환불이 **원래 주문의 trace 아래에 이어진다**
- 문맥이 없으면(이 변경 전 행) 지금처럼 span 없이 처리한다. 주기 작업 자체가 root trace 를 만들지는 않는다(대상이 없는 스캔은 span 이 없다)
- `TraceContinuation` 은 order·payment 의 `common/tracing` 에 각각 둔다. 서비스끼리 모듈을 공유하지 않고(AGENTS.md), `libs/outbox` 는 `adapter.out` 에서만 쓰므로 스케줄러(`adapter.in`)에서 부를 공용 코드를 거기 두지 않는다

### 고르지 않은 것

- **처음(주문 요청) 문맥만 저장하고 바꾸지 않기**: 단순하지만 재전송 span 이 늘 주문 요청 span 의 자식으로 붙어, 어느 단계에서 멈췄다가 다시 보냈는지가 trace 모양에 드러나지 않는다. 완료 후 취소의 보상도 주문 trace 에 붙어 취소 요청과 떨어진다
- **span link 로만 잇기**: 새 trace 를 만들고 원래 trace 를 링크로 가리킨다. 표준 방식이지만 Tempo 화면에서 한 trace 로 펼쳐 보이지 않고, 주문 id 검색이 여전히 trace 여러 개를 돌려준다
- **도메인(`OrderSaga`·`Payment`)에 필드로 두기**: trace 는 기술 관심사라 도메인에 넣지 않는다. 어댑터가 행에만 저장한다

## 결과

- 좋은 점: 정합성이 흔들리는 구간(재전송·보상 시작·결제 보정·늦은 승인 환불)까지 주문 하나 = trace 하나다. 주문 id 검색이 trace 하나를 돌려준다(시나리오 11d). 바뀐 것은 테이블 컬럼 둘과 스케줄러 두 곳
- 나쁜 점
  - 오래 걸린 Saga 는 trace 하나가 길어진다(결제 보정은 몇 분 뒤에도 같은 trace 에 붙는다). Alloy tail sampling 은 trace 를 10초 모아 결정하므로, 늦게 붙는 span 은 decision cache 로 처음 결정을 따른다(ADR 0013). 비율을 낮춘 운영에서는 처음에 버린 trace 의 늦은 오류 span 도 버려질 수 있다. 오류 span 이 있는 trace 를 늘 남기려면 대기 시간을 늘린다
  - 행마다 55바이트가 는다
- 그대로인 것: 메시지 계약·토픽·Saga 상태 전이·멱등 처리는 바뀌지 않는다. Debezium 커넥터 설정도 그대로다(이 컬럼은 CDC 대상이 아니다)
