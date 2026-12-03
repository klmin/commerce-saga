#!/usr/bin/env bash
# 시나리오 23. 재입고 알림: 품절 상품에 신청 → 관리자 입고 → inventory.events → notification 이 신청자에게 한 번 알림
# (docs/scenarios/23-restock-notification.md, ADR 0026)
#
# 준비: inventory·notification-service, gateway(8000) 기동 (Debezium relay 면 inventory-outbox 커넥터도)
# 실행: scripts/smoke-restock-notification.sh
#       k8s: KAFKA_EXEC="kubectl -n commerce exec -i commerce-dual-role-0 --" KAFKA_BOOTSTRAP=localhost:9092 scripts/smoke-restock-notification.sh
#
# 확인하는 것 (시드 5 단종 모니터암 = 재고 0)
#   23a. 품절 상품에 신청하면 201, 다시 신청하면 200(멱등), 내 신청 목록에 있다
#   23b. 관리자가 입고하면 몇 초 안에 신청자에게 재입고 알림이 하나 생기고, 신청은 끝난다(목록에서 빠짐)
#   23c. 살 수 있는 동안에는 신청을 받지 않는다(409 ALREADY_IN_STOCK)
#   23d. 다시 품절되면 새로 신청할 수 있고, 그 신청이 있는 상태에서 늦게 온 옛 이벤트(version 1, inStock=true)를 넣어도
#        알림이 생기지 않고 신청도 그대로다
#   23e. 신청을 취소하면 목록에서 빠진다
# 끝나면 모니터암 재고를 0 으로, 신청을 취소 상태로 돌려놓는다
set -euo pipefail
source "$(dirname "$0")/lib/auth.sh"
source "$(dirname "$0")/lib/products.sh"
export MSYS_NO_PATHCONV=1

GATEWAY_URL=${GATEWAY_URL:-http://localhost:8000}
COMPOSE_FILE=${COMPOSE_FILE:-infra/docker-compose.yml}
KAFKA_EXEC=${KAFKA_EXEC:-docker compose -f $COMPOSE_FILE exec -T kafka}
KAFKA_BOOTSTRAP=${KAFKA_BOOTSTRAP:-localhost:29092}
TIMEOUT_SECONDS=${TIMEOUT_SECONDS:-60}
ARM=$PRODUCT_MONITOR_ARM   # 시드 5: 재고 0
SUBS="$GATEWAY_URL/api/notifications/restock-subscriptions"

fail() { echo "FAIL: $*" >&2; exit 1; }
ok() { echo "  ok  $*"; }
field() { sed -nE "s/.*\"$1\":\"?([^\",}]*)\"?.*/\1/p" | head -1; }

adjust() { # 상품 id, 증감
  curl -sf -X POST "$GATEWAY_URL/api/admin/stocks/$1/adjustments" -H "$(auth "$ADMIN")" \
    -H "Idempotency-Key: smoke-23-$(date +%s%N)-$RANDOM" -H 'Content-Type: application/json' \
    -d "{\"delta\":$2,\"reason\":\"시나리오 23\"}" > /dev/null
}
available() { curl -sf "$GATEWAY_URL/api/stocks/$1" | field available; }
subscribe() { # → HTTP 상태
  curl -s -o /dev/null -w '%{http_code}' -X POST "$SUBS" -H "$(auth "$USER1")" -H 'Content-Type: application/json' \
    -d "{\"productId\":\"$ARM\"}"
}
subscribed() { curl -sf "$SUBS/me" -H "$(auth "$USER1")" | grep -q "\"productId\":\"$ARM\""; }
# 내 알림 중 모니터암 재입고 알림 수
restock_notices() {
  curl -sf "$GATEWAY_URL/api/notifications/me?size=50" -H "$(auth "$USER1")" \
    | grep -oE "\{[^}]*\"type\":\"RestockAvailable\"[^}]*\}" | grep -c "\"productId\":\"$ARM\"" || true
}
wait_until() { # 설명 명령...
  local what=$1; shift
  local deadline=$(( $(date +%s) + TIMEOUT_SECONDS ))
  until "$@"; do
    [ "$(date +%s)" -gt "$deadline" ] && fail "${TIMEOUT_SECONDS}초 안에 $what"
    sleep 1
  done
}

restore() {
  local left
  left=$(available "$ARM" 2>/dev/null || echo 0)
  if [ -n "$left" ] && [ "$left" -gt 0 ]; then
    adjust "$ARM" "-$left" || true
  fi
  curl -s -o /dev/null -X DELETE "$SUBS/$ARM" -H "$(auth "$USER1")" || true
}
trap restore EXIT

[ "$(available "$ARM")" = 0 ] || fail "시드 5(모니터암)의 가용 재고가 0 이 아님 (다른 시나리오가 바꿨는지 확인)"
before=$(restock_notices)

echo "== 23a. 품절 상품에 재입고 알림 신청"
# 알림 서비스가 이 상품을 아직 품절로 알고 있어야 한다(이벤트를 받기 전이면 품절로 본다)
code=$(subscribe)
[ "$code" = 201 ] || [ "$code" = 200 ] || fail "신청 → $code (기대 201)"
[ "$(subscribe)" = 200 ] || fail "다시 신청 → 200 이어야 함 (멱등)"
subscribed || fail "내 신청 목록에 모니터암이 없음"
ok "신청 $code, 다시 신청 200, 내 신청 목록에 있음"

echo "== 23b. 관리자 입고 → 신청자에게 재입고 알림 한 번"
start=$(date +%s)
adjust "$ARM" 3
noticed() { [ "$(restock_notices)" -ge $(( before + 1 )) ]; }
wait_until "재입고 알림이 생기지 않음 (inventory.events·notification-service 확인)" noticed
ok "$(( $(date +%s) - start ))초 안에 재입고 알림 (productId=$ARM)"
subscribed && fail "알림을 받은 신청이 목록에 남아 있음"
ok "알림을 받은 신청은 목록에서 빠짐"

echo "== 23c. 살 수 있는 동안에는 신청하지 않음"
code=$(subscribe)
[ "$code" = 409 ] || fail "입고된 상품 신청 → $code (기대 409)"
ok "입고된 상품 신청 409 (ALREADY_IN_STOCK)"

echo "== 23d. 다시 품절되면 새로 신청할 수 있고, 늦게 온 옛 '살 수 있음' 이벤트는 그 신청에 알리지 않음"
adjust "$ARM" -3
resubscribe() { [ "$(subscribe)" = 201 ]; }
wait_until "다시 품절된 뒤 새 신청이 201 이 아님 (품절 이벤트 반영 확인)" resubscribe
# ACTIVE 신청이 있는 상태에서 옛 이벤트를 넣는다. version 비교가 빠지면 여기서 알림이 생기고 신청이 끝난다
old_event="{\"productId\":\"$ARM\",\"inStock\":true,\"version\":1,\"occurredAt\":\"2020-01-01T00:00:00Z\"}"
# shellcheck disable=SC2086
printf 'type:StockAvailabilityChanged,id:%s\t%s\t%s\n' "$(cat /proc/sys/kernel/random/uuid 2>/dev/null || uuidgen)" \
  "$ARM" "$old_event" | $KAFKA_EXEC /opt/kafka/bin/kafka-console-producer.sh \
  --bootstrap-server "$KAFKA_BOOTSTRAP" --topic inventory.events \
  --reader-property parse.key=true --reader-property parse.headers=true > /dev/null
sleep 3
[ "$(restock_notices)" = $(( before + 1 )) ] || fail "옛 이벤트로 알림이 생김"
subscribed || fail "옛 이벤트로 새 신청이 끝남 (ACTIVE 여야 함)"
ok "다시 신청 201, 옛 이벤트 뒤에도 알림 $(( before + 1 ))건 그대로·신청 남아 있음"

echo "== 23e. 신청을 취소하면 빠짐"
code=$(curl -s -o /dev/null -w '%{http_code}' -X DELETE "$SUBS/$ARM" -H "$(auth "$USER1")")
[ "$code" = 204 ] || fail "신청 취소 → $code (기대 204)"
subscribed && fail "취소한 신청이 목록에 남아 있음"
ok "취소 204, 목록에서 빠짐"

echo "시나리오 23 통과"
