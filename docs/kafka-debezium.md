# Kafka · Debezium 동작 (메시지를 어떻게 실어 나르나)

서비스가 DB 에 쓴 변경이 어떻게 Kafka 메시지가 되어 다른 서비스로 가는지 정리한 문서다.

| 문서 | 다루는 것 |
|---|---|
| **이 문서** | 메시지를 **어떻게** 실어 나르나: 보내는 쪽 outbox → Debezium(스케줄러는 옵션) → 토픽 → 받는 쪽 멱등·DLT |
| [saga-orchestration-kafka.md](saga-orchestration-kafka.md) | Kafka 로 **무엇을 어떤 순서로** 주고받나: 주문 Saga 의 커맨드·응답, 보상, 타임아웃 |

이 문서는 메시지의 종류나 순서와 상관없이 같다. 어떤 메시지든 outbox 에 쓰이면 같은 길로 간다.
- 왜 이렇게 정했는지는 ADR 에 있다: [0004](adr/0004-debezium-outbox-relay.md) outbox relay, [0005](adr/0005-message-key-and-topic-rules.md) 키·토픽, [0006](adr/0006-idempotent-consumer.md) 멱등, [0010](adr/0010-product-search-cqrs-table-cdc.md) 상품 CDC, [0012](adr/0012-retry-in-place-and-dlt.md) DLT

## 1. 한눈에

```mermaid
flowchart LR
  subgraph SVC["보내는 서비스 (order · inventory · point · payment · auth)"]
    biz["비즈니스 변경"]
    ob[("outbox 행<br/>aggregatetype = 토픽<br/>aggregateid = 키<br/>type · payload · traceparent")]
    biz --- ob
  end

  subgraph PG["Postgres (서비스마다 DB 따로)"]
    wal[("WAL<br/>wal_level=logical")]
    slot["replication slot + publication<br/>서비스마다 하나<br/>예: order_outbox_slot · order_outbox_pub"]
    wal --> slot
  end

  subgraph CONNECT["Kafka Connect + Debezium<br/>(compose: connect 컨테이너 · EKS: Strimzi KafkaConnect)"]
    oc["outbox 커넥터 5개<br/>Outbox Event Router"]
    pc["product-cdc 커넥터<br/>ExtractNewRecordState + 토픽 이름 바꾸기"]
  end

  subgraph KAFKA["Kafka (토픽마다 파티션 3)"]
    cmd["*.command"]
    rep["*.reply"]
    evt["*.events"]
    cdc["product.cdc.products"]
    dlt["*.DLT"]
    hb["__debezium-heartbeat.*"]
  end

  subgraph CONS["받는 서비스 (outbox 메시지: inventory · point · payment · order · notification)"]
    pm["processed_message INSERT<br/>(같은 트랜잭션 첫 줄)"]
    work["처리 + 응답 outbox"]
  end

  ob -->|"INSERT 후 바로 DELETE<br/>(테이블은 비어 있음)"| wal
  slot --> oc
  slot --> pc
  oc -->|"aggregatetype 값을 토픽으로"| cmd
  oc --> rep
  oc --> evt
  pc --> cdc
  oc -.->|"10초마다"| hb
  cmd --> pm
  rep --> pm
  evt --> pm
  cdc --> esv["search-service<br/>processed_message 없음<br/>ES 외부 버전 = 원본 LSN<br/>같은·옛 버전이면 건너뜀"]
  pm -->|"처음"| work
  pm -->|"이미 있음"| skip["건너뜀"]
  pm -->|"다시 해도 같은 오류"| dlt
  work -->|"응답도 outbox 로"| ob
```

## 2. 텍스트로 보면

```
[보내는 쪽: 한 트랜잭션]
서비스 코드
 ├ 비즈니스 변경 (예: 주문 생성, 재고 예약)
 └ OutboxWriter.append(토픽, 키, type, payload)
      → outbox 행 INSERT (traceparent 도 같이)
      → Debezium 모드면 같은 트랜잭션에서 바로 DELETE (outbox 테이블은 늘 비어 있다)
 COMMIT  ← 비즈니스 변경과 메시지가 같이 성공하거나 같이 실패한다
           kafkaTemplate.send() 는 비즈니스 코드에서 직접 부르지 않는다

[전달: Debezium]
Postgres WAL (wal_level=logical)
 → 서비스별 replication slot·publication (예: order_outbox_slot · order_outbox_pub, outbox 테이블만)
 → Kafka Connect 의 서비스별 Debezium PostgresConnector (pgoutput)
 → Outbox Event Router 변환
     aggregatetype → 토픽 이름          (예: inventory.command)
     aggregateid   → 메시지 키          (orderId, auth.events 는 userId)
     payload       → 메시지 값 (JSON 펼침)
     id·type·traceparent → 헤더         (id 는 받는 쪽 멱등 키)
     DELETE 이벤트 → 버림 (tombstone 안 냄)
 → Kafka 토픽 (파티션 3, 같은 키 = 같은 파티션 = 주문 단위 순서 보장)

[전달: 상품 CDC]
product_db.products 의 행 변경 (outbox 없이 테이블 그대로)
 → product-cdc 커넥터 (필요한 컬럼만)
 → 변경 후 행만 꺼냄(ExtractNewRecordState) · 키 = 상품 id · 토픽 이름 product.cdc.products
 → 삭제는 tombstone (search-service 가 색인에서 지운다)
 → search-service 는 processed_message·outbox 를 쓰지 않는다. 원본 LSN 을 Elasticsearch 외부 버전으로 써서
   같은 버전·옛 버전(중복·늦게 온 변경)은 색인이 거절한다 (ProductIndexingService, ADR 0010)

[받는 쪽: 한 트랜잭션 (outbox 로 온 커맨드·응답·이벤트. 상품 CDC 는 위처럼 ES 버전으로)]
@KafkaListener
 ├ 첫 줄: processed_message 에 헤더 id INSERT ... ON CONFLICT DO NOTHING
 │   0행(이미 있음) → 아무것도 하지 않고 끝냄 (같은 메시지 재전달)
 ├ 비즈니스 처리 (같은 주문의 재요청이면 처음 결과를 다시 응답)
 └ 응답·이벤트도 outbox 로 → 위 [보내는 쪽] 으로 돌아간다
 COMMIT 뒤에 offset 커밋 → 그 사이에 죽으면 재전달되지만 processed_message 가 막는다 (at-least-once + 멱등)

[실패]
일시 오류 (DB 장애 등)        → 같은 자리에서 계속 재시도 (뒤 메시지가 앞지르지 않게)
다시 해도 같은 오류 (본문 이상) → <토픽>.DLT 로 원본 보존 → scripts/dlt.sh 로 조회·재처리
트래픽 없는 DB                → heartbeat(10초)가 slot 위치를 앞으로 옮겨 WAL 이 쌓이지 않게
```

## 3. 커넥터

모두 `infra/connect/*.json` 에 있다. EKS 는 같은 설정을 Strimzi `KafkaConnector` 로 만든다(`deploy/helm/commerce-saga/templates/debezium.yaml`).

| 커넥터 | DB · 테이블 | slot · publication | 내는 토픽 | 변환 |
|---|---|---|---|---|
| `order-outbox` | `order_db.outbox` | `order_outbox_slot` · `order_outbox_pub` | `inventory.command` · `point.command` · `payment.command` · `order.events` | Outbox Event Router |
| `inventory-outbox` | `inventory_db.outbox` | `inventory_outbox_*` | `inventory.reply` | Outbox Event Router |
| `point-outbox` | `point_db.outbox` | `point_outbox_*` | `point.reply` | Outbox Event Router |
| `payment-outbox` | `payment_db.outbox` | `payment_outbox_*` | `payment.reply` | Outbox Event Router |
| `auth-outbox` | `auth_db.outbox` | `auth_outbox_*` | `auth.events` | Outbox Event Router |
| `product-cdc` | `product_db.products`(필요한 컬럼만) | `product_cdc_slot` · `product_cdc_pub` | `product.cdc.products` | ExtractNewRecordState, 키 = id, RegexRouter |

공통 설정:
- `plugin.name: pgoutput`: Postgres 기본 논리 복제 플러그인
- `snapshot.mode`: outbox 는 `no_data`(스냅샷 없이 slot 의 위치부터 읽는다. `initial` 이면 첫 offset 을 저장하기 전에 재시작할 때 메시지를 잃는다, [ADR 0004](adr/0004-debezium-outbox-relay.md) 위험 5), `product-cdc` 는 `initial`(처음 등록할 때 기존 상품을 보낸다)
- `publication.autocreate.mode: filtered`: 지정한 테이블만 publication 에 넣는다
- `heartbeat.interval.ms: 10000`: `pg_logical_emit_message` 로 10초마다 WAL 에 표시를 남긴다. 트래픽이 없는 DB 에서도 slot 이 앞으로 가서 WAL 이 쌓이지 않는다([시나리오 5](scenarios/05-connector-outage.md))
- `poll.interval.ms: 100`

## 4. 토픽

| 토픽 | 키 | 내는 곳 | 받는 곳 | 종류 |
|---|---|---|---|---|
| `inventory.command` | orderId | order | inventory | 커맨드 |
| `point.command` | orderId | order | point | 커맨드 |
| `payment.command` | orderId | order | payment | 커맨드 |
| `inventory.reply` · `point.reply` · `payment.reply` | orderId | 각 서비스 | order (오케스트레이터) | 응답 |
| `order.events` | orderId | order | inventory(판매 확정) · notification | 이벤트 (코레오그래피) |
| `auth.events` | userId | auth | point (가입 → 포인트 계정) | 이벤트 |
| `product.cdc.products` | 상품 id | product-cdc 커넥터 | search (Elasticsearch 색인) | 테이블 CDC |
| `<위 토픽>.DLT` | 원본 그대로 | 리스너 에러 핸들러 | 운영 도구 `scripts/dlt.sh` | 처리 불가 보관 |
| `__debezium-heartbeat.<커넥터>` | | 커넥터 | (없음) | heartbeat |

- 파티션은 토픽마다 3개다(`infra/docker-compose.yml` 의 `kafka-init`, EKS 는 Strimzi `KafkaTopic`)
- 같은 키는 같은 파티션으로 가므로 한 주문의 메시지는 순서대로 처리된다. 지연 retry 토픽을 쓰지 않는 이유가 이것이다(순서가 깨진다)

## 5. 환경별 relay

outbox 를 Kafka 로 옮기는 방법(relay)은 두 가지가 있고, 같은 outbox 테이블을 쓴다.

| 환경 | relay | 설정 |
|---|---|---|
| EKS (배포 기준) | Debezium (Strimzi `KafkaConnect` + 서비스별 `KafkaConnector`) | 서비스는 `OUTBOX_RELAY_ENABLED=false`. outbox 는 넣고 바로 지운다 |
| compose 전체 실행 (`infra/docker-compose.app.yml`, EC2 포함) | Debezium | `connectors-init` 이 커넥터 7개를 등록한다. `OUTBOX_RELAY_ENABLED=true` 를 넣으면 스케줄러 relay: `product-cdc` 만 등록하고, 스케줄러가 200ms 마다 `FOR UPDATE SKIP LOCKED` 로 읽어 보내고 Kafka ack 를 받은 뒤 지운다 |
| 로컬 개발 (인프라만 띄우고 서비스는 IDE) | 기본 Debezium. 서비스를 띄운 뒤 `scripts/register-connectors.sh` | 등록하기 전의 outbox 쓰기는 롤백된다. Connect 없이 띄우려면 `OUTBOX_RELAY_ENABLED=true`(스케줄러 relay) |

두 방식을 비교한 결과는 [시나리오 7](scenarios/07-relay-comparison.md) 에 있다.

## 6. 하나의 메시지가 가는 길 (예: 재고 예약)

```mermaid
sequenceDiagram
    autonumber
    participant O as order-service
    participant ODB as order_db
    participant DBZ as Debezium (order-outbox)
    participant K as Kafka inventory.command
    participant I as inventory-service
    participant IDB as inventory_db

    O->>ODB: BEGIN · 주문·Saga INSERT · outbox INSERT(ReserveStock) · outbox DELETE · COMMIT
    ODB-->>DBZ: WAL (order_outbox_slot)
    DBZ->>K: 키 orderId · 헤더 id/type/traceparent · 값 payload
    K->>I: 파티션 = hash(orderId) % 3
    I->>IDB: BEGIN · processed_message INSERT(id) ON CONFLICT DO NOTHING
    alt 처음 받은 메시지
        I->>IDB: 재고 예약 · outbox INSERT(StockReserved → inventory.reply) · COMMIT
    else 이미 처리한 id
        I->>IDB: INSERT 가 0행 → 처리하지 않고 끝냄 (건너뜀)
    end
    I->>K: offset 커밋
```

## 7. 운영할 때 볼 것

- **커넥터 상태:** `curl localhost:8088/connectors?expand=status` (compose. 컨테이너 8083 을 호스트 `CONNECT_PORT`, 기본 8088 로 연다), `kubectl -n commerce get kafkaconnector` (EKS)
- **slot 지연:** 커넥터가 멈추면 slot 이 WAL 을 붙잡아 디스크가 찬다. `pg_replication_slots` 의 `confirmed_flush_lsn` 을 본다. Debezium 모드에서 slot(커넥터)이 아직 없거나 만드는 중이면(`confirmed_flush_lsn` 이 비어 있음) 서비스는 기동 때 경고만 남기고, 그 사이의 outbox 쓰기는 `OutboxNotReadyException` 으로 롤백해 메시지를 잃지 않는다(`libs/outbox` 의 `DebeziumSlotCheck`·`OutboxWriter`). 순서: 서비스 기동 → 커넥터 등록 → 트래픽
- **컨슈머 지연·DLT:** Grafana 대시보드 `commerce-saga` (kafka-exporter 의 lag, DLT 메시지 수)
- **DLT 재처리:** `scripts/dlt.sh` ([시나리오 6](scenarios/06-poison-message-dlt.md))
