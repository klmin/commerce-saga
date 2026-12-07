# 시나리오 11. 분산 트레이싱: Saga 한 건이 서비스 다섯 개를 지나도 trace 하나

주문 요청 하나가 order → inventory → point → payment → (order.events) inventory·notification을 거치는 동안 **trace 하나**로 이어지는지 본다. 서비스 간 통신이 전부 outbox를 거친 Kafka 메시지라 HTTP처럼 저절로 이어지지 않는다. trace 문맥을 outbox 행에 저장하고 relay가 헤더로 옮기는 방식이 relay 두 모드(스케줄러, Debezium)에서 모두 동작하는지 확인한다. 설계는 [ADR 0013](../adr/0013-observability.md).

## 재현

1. 인프라(Alloy·Tempo·Loki·Grafana 포함)와 다섯 서비스를 띄운다. relay 모드는 상관없다
2. `scripts/smoke-tracing.sh`
   - 요청에 `traceparent`를 직접 넣어 trace id를 알고 시작한다
   - **11a**: 정상 주문 → `COMPLETED` → Tempo(`GET /api/traces/<id>`)에 span이 다 모일 때까지 기다린 뒤 서비스 다섯 개가 다 있는지, 주문 id로 검색(`{ span.messaging.kafka.message.key = "<orderId>" }`)해서 같은 trace 하나가 나오는지
   - **11b**: 결제 실패 주입(`DECLINE`) → `CANCELLED` → 보상 커맨드·응답까지 같은 trace에 있는지
   - **11d** (2026-11-30 추가, ADR 0022): 결제 지연 주입(`DELAY` 6초 > PG 클라이언트 타임아웃 3초) → 결제 `UNKNOWN` → 결제 보정이 PG 조회로 승인을 확정해 응답 → `COMPLETED`. 그 trace 에 `payment reconcile` span 이 있고, 주문 id 로 검색하면 trace 하나만 나오는지(보정 뒤 응답·그 뒤 단계가 새 trace 로 떨어지지 않음)
   - **11c** (2026-11-24 추가): 11b 의 trace id 로 Loki 를 검색(`{service_name=~".+"} | trace_id="<id>"`)해 order-service(`Saga 진행: …`)와 notification-service(`알림 발송: OrderCancelled …`) 로그가 찾히는지. 서비스 → OTLP → Alloy → Loki (ADR 0013 로그와 수집기)
3. 눈으로 보려면 Grafana(http://localhost:3030) → Explore → Tempo → trace id 또는 TraceQL. span 을 열고 "Related logs" 를 누르면 그 서비스의 같은 trace_id 로그가 Loki 창으로 열린다

CI `e2e`가 두 relay 모드에서 시나리오 2 다음에 이 스크립트를 돈다.

## 기대 결과

| | span (서비스) | 결과 |
|---|---|---|
| 11a 정상 | `http post /orders`(order) → `inventory.command`(inventory) → `inventory.reply`(order) → `point.command`(point) → `point.reply`(order) → `payment.command`(payment) → `payment.reply`(order) → `order.events` × 2(inventory 판매 확정, notification) | 9개, 서비스 5개, 주문 id 검색 = 같은 trace |
| 11d 결제 보정 | 11a 와 같은 흐름에 `payment reconcile`(payment, `Pay` 리스너 span 을 이은 span) 아래로 `payment.reply`(order) 이후가 붙는다. 단계 타임아웃으로 `Pay` 를 재전송하면 `saga timeout`(order) span 도 같은 trace 에 | 주문 id 검색 = 같은 trace 하나 |
| 11b 결제 실패 | 위 정방향 + `point.command`(`RefundPoint`) → `point.reply` → `inventory.command`(`ReleaseStock`) → `inventory.reply` → `order.events` | 보상까지 한 trace |

각 리스너 span에는 `messaging.kafka.message.key`(orderId)와 `messaging.message.type`(`ReserveStock`, `PointUsed` …)이 붙는다.

## 실제 결과

로컬(Windows, Docker Desktop, Debezium relay 모드) 2026-11-23:

```
== 11a. 정상 주문 → trace 하나에 다섯 서비스
  ok  주문 …4461d541 COMPLETED, trace ef9af5c9567bcc05824d225af24395ad
  ok  trace 하나에 다섯 서비스: inventory-service notification-service order-service payment-service point-service
            1 http post /orders
            1 inventory.command process
            1 inventory.reply process
            2 order.events process
            1 payment.command process
            1 payment.reply process
            1 point.command process
            1 point.reply process
  ok  주문 id 로 검색 → 같은 trace 하나
== 11b. 결제 실패 → 보상까지 같은 trace
  ok  주문 …22311e0b CANCELLED, trace cd6d8788bea46399f9b0c26a584ffb59
  ok  trace 하나에 다섯 서비스: inventory-service notification-service order-service payment-service point-service
            1 http post /orders
            2 inventory.command process
            2 inventory.reply process
            2 order.events process
            1 payment.command process
            1 payment.reply process
            2 point.command process
            2 point.reply process
PASS
```

11b의 `inventory.command`·`point.command` 2개는 정방향(`ReserveStock`, `UsePoint`)과 보상(`ReleaseStock`, `RefundPoint`)이다. `order.events` 2개는 `OrderCancelled`를 받은 notification과, 관심 없는 타입이라 건너뛰는 inventory다(span은 받은 메시지마다 생긴다).

CI [2026-11-23 실행](https://github.com/klmin/commerce-saga/actions/runs/45146288339) (PR #27). 두 relay 모드 모두 PASS. scheduler 모드:

```
== 11a. 정상 주문 → trace 하나에 다섯 서비스
  ok  주문 …c9f97011 COMPLETED, trace 44f73581f24d83e1be311040eeccf820
  ok  trace 하나에 다섯 서비스: inventory-service notification-service order-service payment-service point-service
            1 http post /orders
            1 inventory.command process
            1 inventory.reply process
            2 order.events process
            1 payment.command process
            1 payment.reply process
            1 point.command process
            1 point.reply process
  ok  주문 id 로 검색 → 같은 trace 하나
== 11b. 결제 실패 → 보상까지 같은 trace
  ok  주문 …9d9f8b02 CANCELLED, trace c0768963f64bc6c4ce379f8816c0af57
  ok  trace 하나에 다섯 서비스: inventory-service notification-service order-service payment-service point-service
```

debezium 모드도 11a(주문 …32aa13b0, span 9개 구성이 위와 같음, 주문 id 검색 통과)·11b(주문 …2fd6c6d1) 모두 통과했다. 스케줄러 relay 도 Debezium 과 같은 방식(저장한 traceparent 를 헤더로)이라 결과가 같다.

## 확인하면서 본 것

- 주기 작업(단계 타임아웃 스캔 1초, 결제 보정 1초)은 trace를 만들지 않았다(Tempo 최근 10분 검색에 주기 작업 root trace 없음, Debezium 모드). 그래서 trace 목록이 주기 작업으로 덮이지 않는다. 스케줄러 relay는 span 없이 헤더만 옮긴다
- traceparent가 없는 메시지(이 변경 전에 쌓인 이벤트, ~~단계 타임아웃 재전송~~ → ADR 0022 로 이어짐)는 받는 쪽에서 새 trace로 시작한다. 알림 서비스가 밀린 예전 이벤트를 처리할 때 그런 trace가 수십 개 생겼다. 이때도 orderId 검색으로는 찾힌다
- Debezium 모드에서 `traceparent`가 null인 행(타임아웃 재전송)도 커넥터 오류 없이 발행됐다

## OpenTelemetry Java agent 전환 뒤 (2026-12-03, 후속 17, ADR 0029)

- span 은 agent 가 만든다. 시나리오 스크립트는 HTTP 서버 span 이름만 `http post /orders` → `POST /orders` 로 바꿨고, 기대 결과(정상 주문 = 한 trace 에 다섯 서비스, 결제 실패 = 보상까지 한 trace, 주문 id 로 같은 trace, 같은 trace 의 로그가 Loki 에)는 그대로다
- PR #189 CI: `e2e / saga (scheduler)`·`e2e / saga (debezium)` 두 모드와 `k8s / kind` 에서 `scripts/smoke-tracing.sh` 통과. 스케줄러 모드가 통과한 것이 relay 가 저장한 문맥을 현재로 두고 보내는지(agent 가 헤더를 다시 써도 끊기지 않는지)의 확인이다
- trace 안에 SQL·Redis span 이 보이고, 주기 작업(relay 폴링·타임아웃 스캔·정리)만으로 생긴 trace 는 Alloy 의 `drop-no-entry-point` 정책이 버린다. 위의 "주기 작업은 trace 를 만들지 않았다"는 이제 "만들지만 수집기에서 버린다"이다

## 11c 로그 (2026-11-24, 로컬 Debezium 모드)

```
== 11c. 같은 trace 의 로그가 Loki 에 (trace_id 로 검색)
  ok  trace_id 로 찾은 로그의 서비스: notification-service order-service
PASS
```

- Grafana 에서 11b trace 의 notification-service span → "Related logs" → Loki 창에 `{service_name="notification-service"} | trace_id="<id>"` 로 `알림 발송: OrderCancelled …` 한 줄이 열렸다
- 결제 거절은 payment-service 가 로그를 남기지 않아(응답만 보낸다) 11c 는 order·notification 두 서비스로 본다. 그래서 order-service 가 Saga 전이마다 `Saga 진행: <응답> -> <상태>` 를 남기게 했다
- 7개 서비스 모두 Loki 라벨 `service_name` 으로 들어왔다. HTTP 요청 처리 중 로그(예: 결제 장애 주입 변경)도 요청 span 의 trace_id 가 붙는다. 기동 로그는 appender 를 붙이기 전이라 콘솔에만 있다
