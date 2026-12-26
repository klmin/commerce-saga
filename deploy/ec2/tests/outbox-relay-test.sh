#!/usr/bin/env bash
# outbox-relay.sh 와 compose 의 outbox-leftover-init 을 실제 Postgres·Kafka·Connect 로 확인한다 (CI infra 워크플로)
#   1. 스케줄러 relay 설정이면 outbox 커넥터를 만들지 않는다
#   2. outbox 테이블이 있는 서비스의 커넥터만 등록하고 RUNNING 까지 기다린다 (처음 배포인 서비스가 있어도 배포가 멈추지 않게)
#   3. 스케줄러가 남긴 행을 같은 id·순서로 한 번 내보내고 테이블을 비운다. 다시 불러도 그대로다
#   4. connect-watchdog 이 FAILED 인 커넥터를 다시 시작하고, 일부러 멈춘 커넥터는 그대로 둔다
# 준비: docker. 볼륨까지 지우므로 따로 만든 compose 프로젝트에서 돈다
set -euo pipefail
cd "$(dirname "$0")/../../.."

export COMPOSE_PROJECT_NAME=outbox-relay-test POSTGRES_PORT=${POSTGRES_PORT:-25432} KAFKA_PORT=${KAFKA_PORT:-29192} CONNECT_PORT=${CONNECT_PORT:-28088}
DC=(docker compose -f infra/docker-compose.yml -f infra/docker-compose.app.yml)
log() { echo "-- $*"; }
fail() { echo "FAIL: $*" >&2; exit 1; }
# shellcheck source=deploy/ec2/outbox-relay.sh
source deploy/ec2/outbox-relay.sh

trap '"${DC[@]}" down -v --remove-orphans > /dev/null 2>&1' EXIT
"${DC[@]}" up -d --wait --wait-timeout 180 postgres kafka connect
# shellcheck disable=SC2016 # 컨테이너 안의 셸이 푼다
"${DC[@]}" exec -T kafka sh -c 'for t in order.events __debezium-heartbeat.order-outbox __debezium-heartbeat.payment-outbox __debezium-heartbeat.auth-outbox; do
  /opt/kafka/bin/kafka-topics.sh --bootstrap-server localhost:29092 --create --topic "$t" --partitions 1 & done; wait' > /dev/null

resend_leftover_outbox() { "${DC[@]}" run --rm -T --no-deps outbox-leftover-init < /dev/null; }
connectors() { curl -sf "http://localhost:$CONNECT_PORT/connectors" | tr -d '[]"' | tr ',' '\n' | sort | xargs; }
sent_ids() {
  "${DC[@]}" exec -T kafka /opt/kafka/bin/kafka-console-consumer.sh --bootstrap-server localhost:29092 --topic order.events \
    --from-beginning --timeout-ms 8000 --formatter-property print.headers=true 2> /dev/null | grep -oE 'id:[0-9a-f-]{36}' | cut -c4- | xargs
}

# Flyway 처럼 서비스 계정이 테이블을 만든다
create_outbox() {
  local s
  for s in "$@"; do
    "${DC[@]}" exec -T -e PGPASSWORD="${s}_svc" postgres psql -h localhost -U "${s}_svc" -d "${s}_db" -v ON_ERROR_STOP=1 -q <<'SQL'
create table outbox (id uuid primary key, aggregatetype varchar(100) not null, aggregateid varchar(100) not null,
  type varchar(100) not null, payload jsonb not null, created_at timestamptz not null default now(), traceparent varchar(55));
SQL
  done
}
create_outbox order payment   # 나머지 넷은 아직 배포하지 않은 서비스
# 스케줄러가 못 보낸 행. 넣은 순서와 created_at 순서를 다르게 둔다. 파티션이 하나라 순서를 그대로 본다
outbox_psql order_db <<'SQL'
insert into outbox (id, aggregatetype, aggregateid, type, payload, created_at)
select gen_random_uuid(), 'order.events', 'k', 'Leftover', '{}', now() - g * interval '1 second' from generate_series(1, 5) g;
SQL
want=$(outbox_psql order_db -c "select id from outbox order by created_at" < /dev/null | xargs)

echo "== 1. 스케줄러 relay 면 그대로 둔다"
OUTBOX_RELAY_ENABLED=true register_outbox_connectors
OUTBOX_RELAY_ENABLED=true resend_leftover_outbox
[ -z "$(connectors)" ] || fail "커넥터를 만듦: $(connectors)"
[ "$(outbox_psql order_db -c 'select count(*) from outbox' < /dev/null)" = 5 ] || fail "남은 행을 건드림"

echo "== 2. outbox 테이블이 있는 서비스만 등록"
register_outbox_connectors
[ "$(connectors)" = "order-outbox payment-outbox" ] || fail "등록된 커넥터: $(connectors)"

echo "== 3. 남은 행을 한 번 보내고 비운다"
create_outbox auth coupon inventory point
resend_leftover_outbox
[ "$(outbox_psql order_db -c 'select count(*) from outbox' < /dev/null)" = 0 ] || fail "행이 남음"
[ "$(sent_ids)" = "$want" ] || fail "보낸 id·순서가 다름: $(sent_ids) / $want"
resend_leftover_outbox
[ "$(sent_ids)" = "$want" ] || fail "다시 불렀더니 또 보냄: $(sent_ids)"

echo "== 4. FAILED 인 커넥터만 다시 시작"
connect_api() { curl -sf -o /dev/null -H 'Content-Type: application/json' "$@"; }
await_state() { # 커넥터 상태
  for _ in $(seq 60); do
    curl -sf "http://localhost:$CONNECT_PORT/connectors/$1/status" | grep -q "\"state\":\"$2\"" && return 0
    sleep 1
  done
  fail "$1 이 $2 가 되지 않음: $(curl -s "http://localhost:$CONNECT_PORT/connectors/$1/status" | cut -c1-300)"
}
# publication 을 만들 테이블이 없으면 태스크가 FAILED 가 된다. 테이블이 생겨도 스스로 돌아오지 않는다
outbox_psql auth_db -c 'alter table outbox rename to outbox_later' < /dev/null
connect_api -X PUT --data-binary @infra/connect/auth-outbox.json "http://localhost:$CONNECT_PORT/connectors/auth-outbox/config"
await_state auth-outbox FAILED
outbox_psql auth_db -c 'alter table outbox_later rename to outbox' < /dev/null
connect_api -X PUT "http://localhost:$CONNECT_PORT/connectors/payment-outbox/stop"
await_state payment-outbox STOPPED
sleep 5
await_state auth-outbox FAILED
CONNECT_WATCHDOG_INTERVAL_SECONDS=2 "${DC[@]}" up -d --no-deps connect-watchdog
for _ in $(seq 60); do
  s=$(CONNECT_URL="http://localhost:$CONNECT_PORT" CONNECTORS=auth-outbox bash scripts/register-connectors.sh status)
  [ "$s" = "auth-outbox: RUNNING RUNNING " ] && break
  sleep 1
done
[ "$s" = "auth-outbox: RUNNING RUNNING " ] || fail "다시 시작되지 않음: $s"
await_state payment-outbox STOPPED
"${DC[@]}" logs --no-log-prefix connect-watchdog | grep "auth-outbox FAILED"
if "${DC[@]}" logs connect-watchdog | grep payment-outbox; then fail "멈춘 커넥터를 건드림"; fi
echo PASS
