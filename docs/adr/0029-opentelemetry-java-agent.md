# ADR 0029. trace·로그는 OpenTelemetry Java agent 가 만든다 (메트릭은 Micrometer → Prometheus 그대로)

- 상태: 채택 (2026-12-07, PR #189·#190, 시나리오 11 CI 두 모드·k8s)
- 날짜: 2026-12-03

## 배경

ADR 0013 은 trace·로그를 Spring Boot 의 OpenTelemetry 지원으로 보냈다. `spring-boot-starter-opentelemetry`(Micrometer Tracing →
OTel SDK → OTLP)와, 서비스마다 복사한 `OpenTelemetryLoggingConfig`(Logback 에 OTLP appender 를 붙인다)다. 메트릭은 Micrometer 가
`/actuator/prometheus` 로 내고 Alloy 가 긁는다.

이 방식에서 보이지 않는 것이 있다:

- SQL·Redis·HTTP 클라이언트 호출이 span 으로 남지 않는다. "재고 예약이 느리다"를 trace 에서 열어도 그 안의 어느 쿼리가 느린지 모른다
  (주문 Saga 의 병목은 대개 DB 락이다, ADR 0027)
- 계측이 서비스 코드에 흩어져 있다(로그 appender 10벌, Micrometer Tracing 빈을 꺼내는 코드)

같은 사용자의 다른 프로젝트(drive)는 trace 를 OpenTelemetry Java agent 로 바꿨다. 메트릭은 Micrometer → Prometheus 그대로 두고
agent 의 메트릭 내보내기는 껐다. 같은 방식으로 맞추되, 이 저장소에는 agent 가 바로 깨뜨리는 것이 둘 있다.

1. **outbox 를 거친 trace 문맥(ADR 0013).** 비즈니스 트랜잭션은 outbox 에 `traceparent` 를 저장하고 relay 가 Kafka 헤더로 옮긴다.
   agent 는 `KafkaProducer.send` 를 계측해 **보내는 순간의 현재 문맥으로 헤더 `traceparent` 를 다시 쓴다.** 스케줄러 relay 는 주기
   작업이라 그 문맥은 relay 자신의 새 trace 다. 그대로면 주문 한 건이 relay 마다 끊긴다
2. **저장한 문맥을 잇는 주기 작업(ADR 0022).** 단계 타임아웃 재전송·결제 보정은 Micrometer `Tracer`/`Propagator` 로 Saga·결제 행에
   저장한 문맥을 이어 span 을 연다. starter 를 빼면 그 빈이 없다

## 결정

### 1. 무엇이 무엇을 만드나

| | 만드는 것 | 경로 |
|---|---|---|
| 메트릭 | Micrometer (`/actuator/prometheus`), 그대로 | Alloy scrape → Prometheus |
| trace | OpenTelemetry Java agent (바이트코드 계측: Spring MVC·WebFlux·Kafka·JDBC·Lettuce·HTTP 클라이언트) | OTLP → Alloy → Tempo |
| 로그 | agent 가 Logback 에 붙어 보낸다. span 안에서 찍은 로그는 trace_id·span_id 가 함께 | OTLP → Alloy → Loki |

- `spring-boot-starter-opentelemetry`, `opentelemetry-logback-appender`, `OpenTelemetryLoggingConfig` 10벌, `management.tracing`·
  `management.opentelemetry` 설정을 지운다. 앱은 `opentelemetry-api` 만 의존한다(agent 가 없으면 API 는 아무 일도 하지 않는다)
- agent 의 메트릭 내보내기는 끈다(`otel.metrics.exporter=none`). 켜면 같은 지표가 이름만 달리 두 벌 들어간다
- HTTP·리스너 메트릭(`http_server_requests_seconds`, `spring_kafka_listener_seconds`)은 Micrometer Observation 이 그대로 낸다.
  대시보드·경보는 바뀌지 않는다

### 2. agent 를 어떻게 붙이나 — jar 하나, 설정 파일 하나

- 버전은 루트 `build.gradle.kts` 한 곳(`opentelemetry-javaagent`). `./gradlew :otelAgent` 가 `build/otel/opentelemetry-javaagent.jar` 로
  받아 두고, 서비스의 `bootJar`·`test`·`bootRun` 이 이 태스크에 기댄다
- 공통 설정은 `deploy/otel/agent.properties` 하나(`-Dotel.javaagent.configuration-file`). 환경마다 다른 값만 `OTEL_*` 환경변수로 덮는다
  (수집기 주소 `OTEL_EXPORTER_OTLP_ENDPOINT`, 샘플링, resource 속성, 끄기 `OTEL_JAVAAGENT_ENABLED=false`)
- 이미지(`deploy/docker/service.Dockerfile`)는 두 파일을 `/app/otel/` 에 넣고 **실행 인자**로 붙인다. `JAVA_TOOL_OPTIONS` 로 붙이면
  환경마다 그 변수를 덮어쓸 때(EC2 의 DNS 캐시 설정) agent 가 빠진다
- CI·로컬의 `java -jar` 도 같은 두 파일을 붙인다. `service.name` 은 agent 가 jar 안의 `spring.application.name` 을 읽는다

### 3. outbox 를 거친 trace 문맥: 저장은 그대로, 보낼 때 저장한 문맥을 현재로 둔다

- 저장: `OutboxTraceContext` 구현을 OpenTelemetry API 로 바꾼다(`Span.current()` → W3C `traceparent`). Saga·결제 행 저장(ADR 0022)도
  같은 빈을 쓴다
- 스케줄러 relay: 행마다 **저장해 둔 문맥을 현재 문맥으로 두고** `send` 한다(`OutboxTraceContext.runWithin`). agent 가 만드는 보내는
  span 이 원래 trace 의 자식이 되고, 다시 쓴 헤더도 그 trace 다. relay 가 넣는 헤더는 그대로 둔다(agent 가 없을 때도 이어진다)
  - 덤으로 relay 가 보낸 시점이 trace 에 보인다(`<토픽> publish` span: 넣고 나서 보내기까지 걸린 시간)
  - Debezium relay 는 Connect 가 헤더를 옮기고 agent 가 없으므로 바뀌지 않는다
- 받는 쪽은 agent 의 Spring Kafka 계측이 헤더를 이어 처리 span(`<토픽> process`)을 연다. 메시지 키(orderId)는 agent 가 기본으로
  `messaging.kafka.message.key` 에 단다(주문 id 로 trace 찾기, 시나리오 11). 메시지 타입은 `capture-headers=type` 으로
  `messaging.header.type`. 직접 만든 `MessageTracingConvention` 은 지운다
- KafkaTemplate observation 은 지금처럼 꺼 둔다

### 4. 직접 여는 span 두 곳은 OpenTelemetry API 로

- `TraceContinuation`(order: 단계 타임아웃 재전송, payment: 결제 보정): 저장한 `traceparent` 를 부모로 span 을 열고 현재 문맥으로 둔다.
  agent 가 없으면 저장한 문맥만 현재로 두어 traceparent 는 그대로 이어진다
- 재고 커맨드 배치 리스너(ADR 0027): agent 는 배치 호출 전체를 span 하나(각 레코드 trace 로의 link)로 감싼다. 주문 하나 = trace 하나를
  지키려고 커맨드마다 그 레코드 헤더의 `traceparent` 를 부모로 하는 `inventory.command process` span 을 직접 연다(이름·속성은 agent 의
  리스너 span 과 같다)

### 5. 버리는 trace: 시작점이 없는 것

agent 는 `@Scheduled` 실행과 그 안의 SQL 까지 span 으로 만든다. outbox relay 폴링(기본 200ms)·타임아웃 스캔·멱등 기록 정리가 끊임없이
trace 를 만든다. Alloy tail sampling 에 정책 하나를 더한다:

- **뿌리 span 이 HTTP 요청(SERVER)도 받은 메시지(CONSUMER)도 아닌 trace 는 버린다** (`drop-no-entry-point`, OTTL)
- 저장한 문맥을 잇는 일(재전송·보정·relay 전송)은 원래 trace 에 붙으므로 버려지지 않는다. 버려지는 것은 폴링·정리의 SQL 뿐이다
- 앱 안에서 막지 않고 수집기에서 버리는 이유: 코드를 주기 작업마다 감싸지 않아도 되고, 규칙이 "시작점 없는 trace" 하나로 설명된다.
  대가는 그 span 을 만들고 보내는 비용(로컬·CI 규모에서는 작다)
- 다른 정책은 agent 속성 이름으로 바꾼다: actuator 는 `url.path`, 5xx 는 `http.response.status_code`

### 6. 테스트도 agent 를 붙인다

헤더를 잇는 일을 agent 가 하므로 agent 없이 테스트하면 실제 전파를 확인할 수 없다. 모든 앱 모듈의 `test` 에 agent 를 붙이고
내보내기만 끈다. 기존 통합 테스트(재전송이 요청 trace 에 남는다, 묶음 처리 응답이 그 커맨드의 trace 를 잇는다, 보정 응답이 Pay 의
trace 에 남는다)가 그대로 agent 경로를 검증한다. CI 의 시나리오 11(`scripts/smoke-tracing.sh`)은 span 이름만 agent 이름
(`POST /orders`)으로 바꾼다.

## 결과

- 좋아진 것: trace 안에 SQL·Redis·HTTP 클라이언트 span 이 보인다. 로그·trace 설정이 코드에서 빠지고 파일 하나로 모인다. drive 와
  같은 방식이라 운영 지식이 하나다
- 비용: 기동 시간과 메모리(agent 계측). 이미지에 jar 가 하나 늘어난다(약 20MB). agent 를 붙이지 않고 띄우면 trace·로그 내보내기가 없다
  (메트릭은 있다)
  - CPU 가 좁은 곳(kind·CI 러너)에서 서비스 10개가 한꺼번에 뜨면 서비스마다 2~3분이 걸린다. startup probe 를 5분으로, CI 의 기동 대기를
    서비스마다 5분으로 늘렸다. 커넥터가 outbox 테이블보다 먼저 떠 실패해도 다시 시작하도록 KafkaConnector `autoRestart` 를 켰다
- 바뀌는 이름: HTTP 서버 span `http post /orders` → `POST /orders`, 속성 `uri`·`outcome` → `http.route`·`url.path`·
  `http.response.status_code`. Tempo 에서 주문 id 로 찾는 `messaging.kafka.message.key` 는 그대로
- 되돌리기: 이 전환 직전 main 을 `backup/otel-spring-starter` 브랜치로 남겨 둔다
- ADR 0013 의 "outbox 에 문맥을 저장하고 relay 가 헤더로 옮긴다"는 그대로다. 바뀐 것은 문맥을 꺼내고 잇는 도구(Micrometer Tracing →
  OpenTelemetry API + agent)와, relay 가 보낼 때 문맥을 되살리는 한 줄이다
