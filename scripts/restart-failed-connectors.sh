#!/usr/bin/env bash
# FAILED 인 Debezium 커넥터·태스크를 다시 시작한다 (ADR 0004). Kafka Connect 는 스스로 다시 시작하지 않아, 한 번 실패하면 메시지가 멈춘다.
# compose 의 connect-watchdog 이 돌린다(이미지에 bash·jq 가 없어 sh 로 돈다). k8s 는 Strimzi 의 autoRestart 가 같은 일을 한다
# 일부러 멈춘 것(STOPPED·PAUSED)은 건드리지 않는다. 다시 시작해도 계속 실패하면 ConnectorStalled 경보로 본다
# 실행: CONNECT_URL=http://localhost:8088 scripts/restart-failed-connectors.sh          # 30초마다 계속
#       CONNECT_URL=http://localhost:8088 scripts/restart-failed-connectors.sh --once   # 한 번만
set -eu

CONNECT_URL=${CONNECT_URL:-http://localhost:8088}
INTERVAL_SECONDS=${INTERVAL_SECONDS:-30}

restart_failed() {
  # Connect 가 재시작 중이면 이번에는 넘어간다
  names=$(curl -sf -m 10 "$CONNECT_URL/connectors" | tr -d '[]" ' | tr ',' ' ') || return 0
  for c in $names; do
    curl -sf -m 10 "$CONNECT_URL/connectors/$c/status" | grep -q '"state":"FAILED"' || continue
    code=$(curl -s -m 30 -o /dev/null -w '%{http_code}' -X POST \
      "$CONNECT_URL/connectors/$c/restart?includeTasks=true&onlyFailed=true") || true
    echo "$(date -u +%H:%M:%S) $c FAILED → 다시 시작 (HTTP $code). 원인은 connect 로그"
  done
}

if [ "${1:-}" = --once ]; then
  restart_failed
  exit 0
fi
while :; do
  restart_failed
  sleep "$INTERVAL_SECONDS"
done
