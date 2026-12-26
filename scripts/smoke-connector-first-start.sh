#!/usr/bin/env bash
# 시나리오 5b. 커넥터를 처음 연결하는 도중에 Connect 가 죽어도 유실 0 (docs/scenarios/05-connector-outage.md, ADR 0004 위험 5)
#
# 서비스 DB 는 쓰지 않는다. 시험용 DB·토픽·커넥터를 만들고 끝나면 지운다. 커넥터 설정은 배포에 쓰는 order-outbox.json 그대로
# (DB·slot·토픽 이름만 바꿈). Connect 컨테이너를 강제로 끄므로 다른 커넥터도 잠깐 멈췄다가 저장된 offset 부터 이어 간다
#
# 준비: 인프라(infra/docker-compose.yml)만 떠 있으면 된다
# 확인하는 것
#   1. slot 이 완성되면(서비스가 outbox 를 쓰기 시작하는 때) 바로 Connect 를 kill 한다. 저장된 offset 이 없다
#   2. 꺼진 동안 메시지를 쓰고 Connect 를 다시 띄우면 모두 발행된다
set -euo pipefail

CONNECT_URL=${CONNECT_URL:-http://localhost:8088}
COMPOSE_FILE=${COMPOSE_FILE:-infra/docker-compose.yml}
TIMEOUT_SECONDS=${TIMEOUT_SECONDS:-90}
MESSAGES=${MESSAGES:-20}
NAME=connector_probe
CONNECTOR=connector-probe
TOPIC=connector.probe

dc() { docker compose -f "$COMPOSE_FILE" "$@"; }
psql_q() { dc exec -T -e PGPASSWORD=postgres postgres psql -U postgres -d "$1" -v ON_ERROR_STOP=1 -tAqc "$2"; } # db sql
kafka() { local tool=$1; shift; dc exec -T kafka "/opt/kafka/bin/$tool" --bootstrap-server localhost:29092 "$@"; }

wait_until() { # description command...
  local what=$1 deadline=$(( $(date +%s) + TIMEOUT_SECONDS ))
  shift
  while [ "$(date +%s)" -le "$deadline" ]; do
    if "$@"; then return 0; fi
    sleep 0.2
  done
  echo "FAIL: timeout waiting for $what" >&2
  return 1
}
connect_up() { curl -sf "$CONNECT_URL/connectors" > /dev/null; }
slot_ready() { [ "$(psql_q postgres "select count(*) from pg_replication_slots where slot_name = '${NAME}_slot' and confirmed_flush_lsn is not null")" = 1 ]; }
slot_idle() { [ "$(psql_q postgres "select count(*) from pg_replication_slots where slot_name = '${NAME}_slot' and active")" = 0 ]; }
published() { kafka kafka-get-offsets.sh --topic "$TOPIC" | awk -F: '{ n += $3 } END { print n + 0 }'; }
all_published() { [ $(( $(published) - base )) -ge "$MESSAGES" ]; }

# 시험용 커넥터에 요청한다. 이미 없으면(404) 된 것으로 본다. Connect 가 막 떠서 받지 못하면(409 등) wait_until 이 다시 부른다
probe() { # method path
  local code
  code=$(curl -s -o /dev/null -w '%{http_code}' -X "$1" "$CONNECT_URL/connectors/$CONNECTOR$2")
  [[ $code == 2* || $code == 404 ]]
}
# Connect 를 껐다 켰으므로 원래 있던 커넥터가 모두 돌아왔는지 본다
others_running() {
  local c s
  for c in $others; do
    s=$(curl -sf "$CONNECT_URL/connectors/$c/status") || return 1
    [ "$(grep -o '"state":"RUNNING"' <<< "$s" | wc -l)" -ge 2 ] || return 1
  done
}

# 남은 slot 은 WAL 을 계속 붙잡으므로 하나라도 못 지우면 실패로 끝낸다
cleanup() {
  local status=$?
  trap - EXIT
  set +e
  dc start connect > /dev/null 2>&1
  {
    wait_until "connect 기동" connect_up &&
      wait_until "시험용 커넥터 중지" probe PUT /stop &&
      # offset 이 남으면 다음 실행이 지운 slot 의 위치를 찾다 멈춘다. 중지한 커넥터만 지울 수 있다
      wait_until "시험용 offset 삭제" probe DELETE /offsets &&
      wait_until "시험용 커넥터 삭제" probe DELETE "" &&
      wait_until "slot 비활성" slot_idle &&
      psql_q postgres "select pg_drop_replication_slot(slot_name) from pg_replication_slots where slot_name = '${NAME}_slot'" > /dev/null &&
      psql_q postgres "drop database if exists $NAME with (force)" > /dev/null &&
      kafka kafka-topics.sh --delete --if-exists --topic "$TOPIC" > /dev/null &&
      kafka kafka-topics.sh --delete --if-exists --topic "__debezium-heartbeat.$CONNECTOR" > /dev/null &&
      wait_until "원래 커넥터 RUNNING" others_running
  } || { echo "FAIL: 뒷정리를 끝내지 못함" >&2; status=1; }
  [ "$status" = 0 ] && echo PASS
  exit "$status"
}
others=$(curl -sf "$CONNECT_URL/connectors" | grep -oE '"[^"]+"' | tr -d '"' | grep -vx "$CONNECTOR" || true)
trap cleanup EXIT

echo "== 5b. 커넥터 첫 연결 중 Connect 강제 종료 → 유실 0"
psql_q postgres "create database $NAME"
psql_q "$NAME" "create table outbox (id uuid primary key, aggregatetype varchar(100) not null, aggregateid varchar(100) not null,
  type varchar(100) not null, payload jsonb not null, traceparent varchar(55), created_at timestamptz not null default now())"
for t in "$TOPIC" "__debezium-heartbeat.$CONNECTOR"; do
  kafka kafka-topics.sh --create --if-not-exists --topic "$t" --partitions 1 --replication-factor 1 > /dev/null
done

base=$(published)

# shellcheck disable=SC2016 # ${env:...} 는 Connect 가 푸는 표시라 글자 그대로 찾는다
sed -e 's/order_svc/postgres/; s/\${env:ORDER_DB_PASSWORD}/postgres/' \
    -e "s/order_db/$NAME/; s/order-outbox/$CONNECTOR/; s/order_outbox/$NAME/" infra/connect/order-outbox.json \
  | curl -sf -o /dev/null -X PUT -H 'Content-Type: application/json' --data-binary @- "$CONNECT_URL/connectors/$CONNECTOR/config"
wait_until "slot 완성" slot_ready
dc kill connect > /dev/null 2>&1
echo "  ok  slot 완성 직후 Connect 강제 종료"

# OutboxWriter(Debezium 모드)처럼 한 트랜잭션에서 넣고 바로 지운다
for i in $(seq 1 "$MESSAGES"); do
  echo "begin; insert into outbox (id, aggregatetype, aggregateid, type, payload) values (gen_random_uuid(), '$TOPIC', '$i', 'Probe', '{\"n\": $i}'); delete from outbox; commit;"
done | dc exec -T -e PGPASSWORD=postgres postgres psql -U postgres -d "$NAME" -v ON_ERROR_STOP=1 -q
echo "  ok  꺼진 동안 메시지 ${MESSAGES}건 커밋"

dc start connect > /dev/null 2>&1
wait_until "메시지 ${MESSAGES}건 발행" all_published || { echo "FAIL: ${MESSAGES}건 중 $(( $(published) - base ))건만 발행됨" >&2; exit 1; }
echo "  ok  다시 뜬 뒤 발행 $(( $(published) - base ))건"
