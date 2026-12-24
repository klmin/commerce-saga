#!/usr/bin/env bash
# rollout.sh 를 실제 Docker 로 돌린다 (ADR 0046). 가짜 ALB 가 요청을 계속 보내는 동안 컨테이너를 바꾸고 실패한 요청을 센다.
# 시간은 줄여서 본다: ALB 헬스체크 1초 × 2번, 앱 대기 4초. 사용: bash deploy/ec2/tests/rollout-test.sh (docker·node 필요, 약 1분)
set -euo pipefail
cd "$(dirname "$0")"

WORK=$(mktemp -d)
export VERSION=v1 DRAIN_MS=4000
export ALB_PROBE_TIMEOUT=10 ALB_SETTLE=4
DC=(docker compose -f rollout-compose.yml)
log() { echo "  [$(date +%H:%M:%S)] $*"; }
alb_pid=
cleanup() {
  [ -z "$alb_pid" ] || kill "$alb_pid" 2> /dev/null || true
  "${DC[@]}" down -t 1 > /dev/null 2>&1 || true
  rm -rf "$WORK"
}
trap cleanup EXIT

# shellcheck source=deploy/ec2/rollout.sh
source ../rollout.sh

fail() { echo "FAIL $*" >&2; exit 1; }
port() { docker port "$("${DC[@]}" ps -q app)" 8000/tcp | sed 's/.*://'; }

start_alb() {
  node rollout-fake.mjs alb "$@" > "$WORK/alb.json" 2> "$WORK/alb.err" &
  alb_pid=$!
  for _ in $(seq 50); do grep -q ready "$WORK/alb.err" && return 0; sleep 0.2; done
  fail "가짜 ALB 가 시작되지 않음: $(cat "$WORK/alb.err")"
}
stop_alb() {
  kill "$alb_pid"
  wait "$alb_pid" || true
  alb_pid=
  echo "  $(cat "$WORK/alb.json")"
}
failed() { jq .failed "$WORK/alb.json"; }
served() { jq --arg v "$1" '.versions[$v] // 0' "$WORK/alb.json"; }

"${DC[@]}" up -d --wait > "$WORK/up" 2>&1 || fail "앱이 뜨지 않음: $(cat "$WORK/up")"

echo "== 1. 포트를 번갈아 두 번 바꿔도 실패한 요청이 없다"
first=$(port)
start_alb 18000 18001
VERSION=v2 rollout app 8000
second=$(port)
VERSION=v3 rollout app 8000
third=$(port)
stop_alb
[ "$first" != "$second" ] && [ "$first" = "$third" ] || fail "포트가 번갈아 바뀌지 않음: $first → $second → $third"
[ "$(failed)" = 0 ] || fail "실패한 요청이 있다"
[ "$(served v2)" -gt 0 ] && [ "$(served v3)" -gt 0 ] || fail "새 버전이 요청을 받지 않음"

echo "== 2. ALB 가 새 포트를 보지 않으면 새 것을 지우고 옛 것이 계속 받는다"
start_alb "$third"
if (VERSION=v4 rollout app 8000) 2> "$WORK/err"; then fail "ALB 가 보지 않는데 옛 컨테이너를 내렸다"; fi
grep -q "ALB 헬스체크" "$WORK/err" || fail "이유를 알리지 않음: $(cat "$WORK/err")"
stop_alb
[ "$(port)" = "$third" ] || fail "옛 컨테이너가 남아 있지 않음"
[ "$(failed)" = 0 ] && [ "$(served v3)" -gt 0 ] && [ "$(served v4)" = 0 ] || fail "옛 버전이 계속 받지 않음"

echo "== 3. (대조) 앱이 기다리지 않고 바로 닫으면 실패한 요청이 생긴다"
VERSION=v5 DRAIN_MS=0 "${DC[@]}" up -d --wait > /dev/null 2>&1
start_alb 18000 18001
VERSION=v6 DRAIN_MS=0 rollout app 8000
stop_alb
[ "$(failed)" -gt 0 ] || fail "끊김을 재지 못한다"

echo PASS
