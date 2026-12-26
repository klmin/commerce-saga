#!/usr/bin/env bash
# outbox 를 Debezium 으로 내보내기 위한 배포 단계 (ADR 0004). deploy.sh 가 source 한다 (테스트: tests/outbox-relay-test.sh)
# 부르는 쪽이 정하는 것: DC(docker compose 명령 배열), log 함수, set -euo pipefail
# 사이트 설정에 OUTBOX_RELAY_ENABLED=true 가 있으면(스케줄러 relay) 둘 다 아무것도 하지 않는다

OUTBOX_SERVICES="auth coupon inventory order payment point"

scheduler_relay() {
  "${DC[@]}" config --format json order-service | grep '"OUTBOX_RELAY_ENABLED": "true"' > /dev/null
}

outbox_psql() { # db, 나머지는 psql 인자
  local db=$1
  shift
  "${DC[@]}" exec -T postgres psql -U postgres -d "$db" -v ON_ERROR_STOP=1 -qtAX "$@"
}

# 서비스를 바꾸기 전에 커넥터를 등록한다. Debezium 모드의 서비스는 slot 이 없으면 쓰기를 롤백하므로(주문·가입 실패) 커넥터가 먼저다.
# outbox 테이블이 아직 없는 서비스(처음 배포)는 뺀다. 그 서비스가 뜬 뒤 compose up 의 connectors-init 이 등록한다
register_outbox_connectors() {
  local s connectors=
  if scheduler_relay || [ -z "$("${DC[@]}" ps -q --status running connect)" ]; then return 0; fi
  for s in $OUTBOX_SERVICES; do
    if [ "$(outbox_psql "${s}_db" -c "select to_regclass('public.outbox') is not null" < /dev/null)" = t ]; then
      connectors+="$s-outbox "
    fi
  done
  [ -n "$connectors" ] || return 0
  log "outbox 커넥터 준비"
  "${DC[@]}" run --rm -T --no-deps -e CONNECTORS="$connectors" connectors-init < /dev/null
}

# 스케줄러가 못 보내고 남긴 행을 커넥터로 내보낸다. 서비스가 모두 Debezium 모드로 바뀌고 커넥터가 RUNNING 인 뒤에 부른다
resend_leftover_outbox() {
  local s left
  if scheduler_relay; then return 0; fi
  for s in $OUTBOX_SERVICES; do
    left=$(outbox_psql "${s}_db" -c "select count(*) from outbox" < /dev/null)
    [ "$left" != 0 ] || continue
    log "${s}_db outbox 에 남은 $left 행을 다시 보낸다"
    outbox_psql "${s}_db" < scripts/resend-leftover-outbox.sql
  done
}
