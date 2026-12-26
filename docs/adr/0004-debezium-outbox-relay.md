# ADR 0004. Outbox relay: 기본은 Debezium(CDC), 스케줄러는 옵션

- 상태: 채택
- 날짜: 2026-11-23

## 배경

모든 메시지는 outbox를 거친다(비즈니스 변경 + outbox INSERT = 한 트랜잭션). outbox 행을 Kafka로 옮기는 relay가 두 가지 있다 (3-C-1, PR #20).

| | 스케줄러 relay (`libs/outbox`) | Debezium relay (Kafka Connect + Outbox Event Router) |
|---|---|---|
| 읽는 곳 | outbox 테이블을 주기적으로 조회 (`FOR UPDATE SKIP LOCKED`) | WAL (logical replication slot, `pgoutput`) |
| 발행 후 | ack를 기다린 뒤 행 삭제 | 서비스가 같은 트랜잭션에서 넣고 바로 지움. Debezium은 INSERT만 발행 |
| 순서 | `created_at`(트랜잭션 시작 시각) 순. 인스턴스가 여럿이면 같은 키도 바뀔 수 있음 | WAL **커밋 순서** 그대로 |
| 필요한 것 | 서비스만 | Kafka Connect, slot·publication, replication 권한 |

브리프는 처음부터 "스케줄러로 시작해 Debezium으로 교체"였다. 3-C-1에서 두 모드를 같은 코드로 고를 수 있게 만들었고(`outbox.relay.enabled`), 이 ADR은 측정과 장애 시나리오를 근거로 어느 쪽을 기준으로 삼을지 정한다.

## 근거

### 측정 (시나리오 7)

진행 중인 Saga 최대 5건, 주문 30건. 로컬(지연·유휴)과 CI(주문당 커밋, 측정기 조회 차감 후):

| | 스케줄러 (200ms) | Debezium (poll 500ms, 기본) | Debezium (poll 100ms) |
|---|---|---|---|
| Saga 완료 지연 p50 / p95 | 776 / 1271 ms | 2449 / 3656 ms | 811 / **922** ms |
| 유휴 커밋 (DB 4개 합) | 19.6 /s | 1.5 /s | **0.8 /s** (heartbeat) |
| 유휴 outbox 스캔 (30초) | 574 | 0 | 0 |
| CI 완료 지연 p50 / p95 | 1106 / 2277 ms | — | 821 / **1115** ms |
| CI 부하 중 커밋 / 주문 | 16.2 | — | 16.1 |

- **가장 큰 차이는 유휴 부하다.** 스케줄러는 트래픽이 없어도 서비스마다 초당 5번 outbox를 조회한다. 인스턴스를 늘리면 그만큼 곱해진다
- 적은 부하에서 지연 p50은 크게 다르지 않고(로컬 776 대 811, CI 1106 대 821 ms), p95는 두 환경 모두 Debezium이 더 고르다. 30건이 한꺼번에 몰린 버스트에서는 스케줄러 p50이 2083 ms, Debezium(poll 100ms)이 876 ms였다
- 스케줄러는 **지연과 유휴 부하를 맞바꾼다.** 지연을 줄이려 간격을 줄이면 트래픽이 없어도 DB 조회가 그만큼 는다. Debezium은 폴링하지 않으므로 `poll.interval.ms`를 줄여도 DB 부하가 늘지 않는다. 단 **기본값 500ms로는 스케줄러보다 3배 느렸다.** 커넥터에 `poll.interval.ms=100`을 둔다
- 주문당 커밋은 두 모드가 비슷하다. Debezium으로 바꿔 줄어드는 것은 주문 처리 비용이 아니라 트래픽과 무관하게 드는 폴링 비용이다

### 장애 (시나리오 5)

- 커넥터를 멈춘 동안의 메시지는 WAL에 남고, 재개하면 slot 위치부터 다시 읽어 **유실 0**. 다시 나간 메시지는 `id`가 같아 컨슈머가 걸러 **중복 반영 0** (ADR 0006)
- 스케줄러에서 같은 상황(Kafka 장애 등)은 outbox 행이 테이블에 쌓이는 것으로 보인다. Debezium에서는 **slot이 WAL을 붙잡는** 것으로 나타나고, WAL은 클러스터 전체 것이라 다른 DB까지 영향을 준다

### 순서

스케줄러는 `created_at` 순으로 읽어 커밋 순서와 다를 수 있고, 인스턴스가 여럿이면 같은 주문의 메시지가 서로 다른 인스턴스에서 나가 순서가 바뀔 수 있다 (ADR 0005의 알려진 한계). Debezium은 WAL 커밋 순서로 나가므로 서비스 인스턴스 수와 무관하게 순서가 지켜진다.

**2026-12-06 보강: 스케줄러 relay 의 같은 키 순서.** 스케줄러는 `debezium.enabled=false` 로 배포할 수 있는 대안이라, 위 두 한계를 relay 쪽에서 줄였다. 둘 다 고치기 전 코드에서 테스트로 재현했다 (`SchedulerOutboxRelayIntegrationTest`).

| 한계 | 재현 | 고친 것 |
|---|---|---|
| 인스턴스 A 가 앞 메시지를 보내는 중에 같은 키의 뒤 메시지가 커밋되면, B 가 `SKIP LOCKED` 로 뒤 메시지를 가져가 먼저 보낸다 | 보낸 순서가 [뒤, 앞] | 배치 트랜잭션 첫 줄에서 `pg_try_advisory_xact_lock`. 못 잡은 인스턴스는 그 주기를 건너뛰어, 보내는 쪽이 늘 하나다. 트랜잭션 잠금이라 인스턴스가 죽으면 연결과 함께 풀린다 |
| `created_at` 이 트랜잭션 시작 시각(`now()`)이라, 먼저 시작해 애그리거트 행 락을 기다린 트랜잭션의 메시지가 먼저 커밋된 트랜잭션의 것보다 앞선다 | 두 행이 커밋된 뒤 한 번에 읽으면 [뒤, 앞] | `OutboxWriter` 가 `created_at = clock_timestamp()`(넣는 시각)로 넣는다. 같은 애그리거트의 트랜잭션은 행 락을 잡은 뒤 쓰므로 같은 키 안에서 넣는 시각 순서 = 커밋 순서다. 같은 시각이면 `id`(UUIDv7) 순 |

남는 것: 보내는 인스턴스가 하나라 relay 처리량이 인스턴스 수와 함께 늘지 않는다(폴링은 인스턴스마다 그대로). 행 락을 공유하지 않는 트랜잭션 사이의 순서는 여전히 커밋 순서와 다를 수 있다(지금 같은 키 메시지는 주문 Saga 행 락, 재고 행 락 안에서 쓰거나 한 파티션을 차례로 처리하는 리스너에서 쓴다). 운영 기준이 Debezium 인 결정은 그대로다. Debezium 모드는 relay 가 뜨지 않고 `created_at` 을 쓰지 않아 영향이 없다.

**2026-12-26 보강: EC2 도 Debezium.** 운영 기준을 Debezium 으로 정해 두고도 compose 전체 실행과 EC2 는 스케줄러로 돌고 있었다. Connect 는 상품 검색 CDC 때문에 이미 떠 있어 커넥터만 더하면 됐다.

- `infra/docker-compose.app.yml` 의 기본을 Debezium 으로 바꿨다. `OUTBOX_RELAY_ENABLED=true` 하나로 서비스와 커넥터 등록이 함께 스케줄러로 바뀐다
- EC2 배포 순서: 커넥터 등록(`deploy/ec2/outbox-relay.sh`) → 서비스 롤링 → 스케줄러가 남긴 행 다시 보내기(`outbox-leftover-init`. 예전 볼륨을 쓰는 로컬 compose 도 같다). 커넥터가 없으면 Debezium 모드의 서비스는 쓰기를 롤백하므로 먼저 등록한다. 롤링 동안 두 relay 가 함께 보내는 중복은 컨슈머가 `id` 로 거른다
- 되돌리기: 옛 release 커밋으로 배포하면 서비스만 스케줄러로 돌아가고 커넥터는 남는다. 중복만 생기고 잃지 않는다. 커넥터를 지우는 것은 PROGRESS 7절의 순서로 한다

**2026-12-26 보강: 커넥터가 멈춘 것을 바로 알고 다시 시작한다.** 이제 모든 메시지가 커넥터에 달려 있는데, compose·EC2 에서는 실패한 커넥터가 그대로 멈춰 있었고 경보는 slot 적체(운영 1GB)뿐이라 메시지가 적으면 한참 뒤에야 울렸다.

- 다시 시작: Kafka Connect 는 FAILED 인 커넥터를 스스로 다시 시작하지 않는다. compose 의 `connect-watchdog`(`scripts/restart-failed-connectors.sh`)이 30초마다 보고 다시 시작한다. 일부러 멈춘 것(STOPPED·PAUSED)은 그대로 둔다. k8s 는 Strimzi 의 `autoRestart` 가 한다
- 경보: 커넥터 상태가 아니라 heartbeat 토픽이 끊긴 것을 본다(`ConnectorStalled`, ADR 0013). 상태는 RUNNING 인데 막힌 경우(위험 2)도 잡고, 이미 있는 kafka-exporter 지표라 compose 와 k8s 가 같은 규칙을 쓴다
- 스케줄러 relay 로 바꾸고 커넥터를 지우면 heartbeat 토픽에 기록이 남아 이 경보가 계속 울린다. 그 토픽도 지우고 다시 만든다

## 결정

1. **운영(배포) 기준 relay는 Debezium**이다. CI e2e는 두 모드를 모두 돌리고, 장애 시나리오(5)는 Debezium 기준으로 증명한다. 이후 k8s 배포(후속 3)도 Debezium 모드로 구성한다
2. **코드 기본값도 Debezium 이다**(`outbox.relay.enabled=false`, 2026-12-26 변경). 처음에는 스케줄러를 기본으로 뒀다. Connect 없이 Debezium 모드로 띄우면 넣고 바로 지운 메시지가 조용히 사라졌기 때문이다. 지금은 slot·publication 이 없으면 `OutboxWriter` 가 쓰기를 롤백하므로(`DebeziumRelayReadiness`) 잃지 않고 바로 드러난다. 스케줄러는 `OUTBOX_RELAY_ENABLED=true` 로 켜는 옵션이다: Connect 없이 도는 통합 테스트(Gradle 이 넣는다), 로컬에서 서비스만 띄울 때, Debezium 을 쓸 수 없는 환경. 시간 기준 작업(Saga 타임아웃·결제 보정·정리)의 스케줄러는 relay 와 상관없이 늘 돈다
3. 커넥터 설정 (`infra/connect/<서비스>-outbox.json`)
   - `poll.interval.ms=100` — 지연 (위 측정)
   - `heartbeat.interval.ms=10000` + `heartbeat.action.query = select pg_logical_emit_message(false, 'heartbeat', …)` + `message.prefix.exclude.list=heartbeat` — outbox 변경이 없는 DB에서도 slot 확인 위치가 10초마다 앞으로 간다. 별도 heartbeat 테이블·publication 변경 없이 논리 메시지로 처리하고, 메시지 자체는 발행하지 않는다. heartbeat 토픽 `__debezium-heartbeat.<커넥터>`는 `kafka-init`이 만든다(브로커 자동 생성은 꺼 둠)

## 결과와 위험

- 좋은 점: 유휴 DB 부하가 사실상 0, 지연이 폴링 간격에 묶이지 않음(꼬리 지연이 고르고 버스트에 강함), 같은 키 순서가 인스턴스 수와 무관
- 비용: Kafka Connect를 운영해야 한다(배포·모니터링·버전을 브로커와 맞추기). 커넥터·slot이 서비스 DB마다 하나
- **위험 1. slot WAL 적체**: 커넥터가 멈추면 slot이 WAL을 붙잡아 Postgres 디스크가 찬다. 멈춘 동안에는 heartbeat도 소용없다. 대응: slot 적체(`pg_wal_lsn_diff(pg_current_wal_lsn(), confirmed_flush_lsn)`) 경보를 후속 관측성에서 붙인다. `max_slot_wal_keep_size`로 상한을 둘 수 있지만 넘으면 slot이 무효화되어 **그 사이 메시지를 잃으므로** 지금은 두지 않는다(유실보다 디스크 경보 후 조치를 택함)
- **위험 2. 없는 토픽으로 라우팅되면 커넥터가 조용히 멈춘다**: 로컬에서 실제로 겪었다. 3-C-1 때 테스트로 넣은 `aggregatetype = 'x'` 행 하나 때문에 order 커넥터가 약 2.5시간 동안 아무것도 발행하지 못했는데, 상태는 계속 `RUNNING`이었다. Connect 프로듀서의 `max.block.ms`가 사실상 무한이라 토픽 메타데이터를 기다리며 막힌 것이다(브로커 자동 생성은 꺼 둠). 같은 행은 스케줄러 모드에서도 배치를 계속 롤백시켜 outbox 전체를 막는다. 즉 두 모드 모두 "해당 서비스의 발행 정지"이고 차이는 보이는 방식이다. 대응: 토픽 이름은 코드 상수(`messaging-contract`)로만 쓰고 사람이 outbox에 직접 넣지 않는다. 막힘은 위의 slot 적체 경보로 잡힌다(heartbeat도 같은 태스크라 함께 멈춰 적체가 늘어난다). `producer.override.max.block.ms`로 태스크를 FAILED로 만드는 방법도 있지만, 그러면 브로커 일시 장애에도 태스크가 죽어 수동 재시작이 필요해져 택하지 않았다
- **위험 3. 모드 전환 시 중복**: 스케줄러로 돌던 동안의 outbox INSERT도 WAL에 있어, 커넥터를 다시 켜면 이미 보낸 메시지가 다시 나간다(로컬에서 확인, 결과는 컨슈머가 걸러 변화 없음). 전환은 커넥터 삭제·slot 정리 또는 그 중복을 감수하는 것으로 한다 (PROGRESS 7절). 단 커넥터 삭제는 `false` 인스턴스가 모두 내려가고, 그 뒤의 WAL 위치(`pg_current_wal_lsn()`)까지 slot의 `confirmed_flush_lsn`이 따라온 뒤에 한다. 먼저 지우면 그 인스턴스가 넣고 바로 지운 메시지를 발행할 relay가 없어 유실된다 (2026-11-24 보강, 순서는 PROGRESS 7절)
- **위험 4. slot 생성 전 쓰기**: 서비스가 slot보다 먼저 트래픽을 받으면 그 메시지는 발행되지 않는다. slot은 만드는 중에도 `pg_replication_slots`에 보이지만, 그때 돌던 트랜잭션이 끝난 뒤가 읽기 시작점이라 그 트랜잭션의 outbox도 발행되지 않는다. `OutboxWriter`는 시작점(`confirmed_flush_lsn`)이 정해진 slot이 있을 때만 쓰고, 아니면 롤백한다. 배포 순서(서비스 기동 → 커넥터 등록 → 트래픽)를 지키고, 기동 시 `DebeziumSlotCheck` 경고를 본다
- **위험 5. 첫 offset 저장 전 재시작** (2026-12-26 재현하고 고침): slot이 완성되면 서비스는 바로 outbox를 쓰는데, Connect가 첫 offset을 저장하기 전에 죽으면 다시 뜬 커넥터에는 offset이 없다. `snapshot.mode=initial`이면 스냅숏을 다시 뜨고 **현재 WAL 위치**부터 읽어, slot이 붙잡고 있던 그 사이 메시지를 건너뛴다. 커넥터는 `RUNNING`이라 겉으로 보이지 않는다. outbox 커넥터를 `snapshot.mode=no_data`로 바꿔 offset이 없으면 slot의 위치부터 읽게 했다([시나리오 5b](../scenarios/05-connector-outage.md#5b-첫-offset-을-저장하기-전에-connect-가-죽음)). 대신 slot을 만들기 전부터 테이블에 있던 행은 커넥터가 보내지 않는다. Debezium 모드는 넣고 바로 지워 그런 행이 없고, 스케줄러에서 바꿀 때는 스케줄러가 다 비운 뒤 내린다(PROGRESS 7절). `product-cdc`는 처음 적재에 스냅숏이 필요해 `initial`로 둔다. 스냅숏을 다시 뜨면 지금 행을 모두 다시 보내므로 만들기·고치기는 잃지 않는다

## 다시 검토할 때

- Connect 운영이 부담인 환경(작은 팀, 관리형 Kafka에 Connect가 없음)이면 스케줄러로 돌아가도 정합성은 같다. 지연과 유휴 부하만 다르다
- 처리량이 커서 Postgres 커넥터의 단일 태스크가 병목이 되면, 서비스 DB를 더 나누거나 스케줄러 relay를 키 범위로 분할하는 방안을 비교한다
