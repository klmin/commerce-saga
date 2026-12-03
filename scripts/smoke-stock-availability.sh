#!/usr/bin/env bash
# 시나리오 22. 품절 검색 읽기 모델: 재고 "살 수 있음 ↔ 품절" 전환이 몇 초 안에 검색 결과(inStock)에 반영된다
# (docs/scenarios/22-stock-availability-search.md, ADR 0025)
#
# 준비: 인프라(elasticsearch, connect 포함), inventory-service, product-service, search-service(8089), gateway(8000),
#       product-cdc 커넥터 등록 (Debezium relay 면 inventory-outbox 커넥터도)
# 실행: scripts/smoke-stock-availability.sh
#       k8s: KAFKA_EXEC="kubectl -n commerce exec -i commerce-dual-role-0 --" KAFKA_BOOTSTRAP=localhost:9092 scripts/smoke-stock-availability.sh
#
# 확인하는 것 (시드 5 단종 모니터암 = 재고 0, 판매 중지 → 검색은 onSaleOnly=false 로)
#   22a. 처음 상태: 재고가 있는 시드(키보드)는 inStock=true(처음 한 번 알림), 재고 0 인 시드(모니터암)는 inStock=false.
#        inStockOnly=true 면 모니터암이 빠진다
#   22b. 관리자가 모니터암에 입고하면 몇 초 안에 inStock=true, inStockOnly 에도 나온다
#   22c. 다시 0 까지 차감하면 inStock=false
#   22d. 늦게 온 옛 이벤트(version 1, inStock=true)를 토픽에 넣어도 품절이 되돌아가지 않는다
# 끝나면 모니터암 재고를 0 으로 돌려놓는다
set -euo pipefail
source "$(dirname "$0")/lib/auth.sh"
source "$(dirname "$0")/lib/products.sh"
export MSYS_NO_PATHCONV=1

GATEWAY_URL=${GATEWAY_URL:-http://localhost:8000}
COMPOSE_FILE=${COMPOSE_FILE:-infra/docker-compose.yml}
KAFKA_EXEC=${KAFKA_EXEC:-docker compose -f $COMPOSE_FILE exec -T kafka}
KAFKA_BOOTSTRAP=${KAFKA_BOOTSTRAP:-localhost:29092}
TIMEOUT_SECONDS=${TIMEOUT_SECONDS:-60}
ARM=$PRODUCT_MONITOR_ARM     # 시드 5: 재고 0, 판매 중지
KEYBOARD=$PRODUCT_KEYBOARD   # 시드 1: 재고 있음

fail() { echo "FAIL: $*" >&2; exit 1; }
ok() { echo "  ok  $*"; }
field() { sed -nE "s/.*\"$1\":\"?([^\",}]*)\"?.*/\1/p" | head -1; }
urlencode() { python3 -c 'import sys,urllib.parse;print(urllib.parse.quote(sys.argv[1]))' "$1" 2>/dev/null \
  || node -e 'console.log(encodeURIComponent(process.argv[1]))' "$1"; }

adjust() { # 상품 id, 증감
  curl -sf -X POST "$GATEWAY_URL/api/admin/stocks/$1/adjustments" -H "$(auth "$ADMIN")" \
    -H "Idempotency-Key: smoke-22-$(date +%s%N)-$RANDOM" -H 'Content-Type: application/json' \
    -d "{\"delta\":$2,\"reason\":\"시나리오 22\"}" > /dev/null
}
available() { # 상품 id
  curl -sf "$GATEWAY_URL/api/stocks/$1" | field available
}
# 검색 결과에서 상품의 inStock (결과에 없으면 빈 값). 판매 중지 상품도 보이게 onSaleOnly=false
in_stock() { # 검색어 상품id [추가 쿼리]
  local out
  out=$(curl -s -w '\n%{http_code}' "$GATEWAY_URL/api/search/products?q=$(urlencode "$1")&onSaleOnly=false${3:-}")
  [ "$(tail -n1 <<< "$out")" = 200 ] || return 0
  head -n -1 <<< "$out" | grep -oE "\{\"id\":\"$2\",[^}]*\}" | field inStock || true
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
}
trap restore EXIT

[ "$(available "$ARM")" = 0 ] || fail "시드 5(모니터암)의 가용 재고가 0 이 아님 (다른 시나리오가 바꿨는지 확인)"

echo "== 22a. 처음 상태: 재고 있는 시드는 살 수 있음, 재고 0 인 시드는 품절"
keyboard_in() { [ "$(in_stock "키보드" "$KEYBOARD")" = true ]; }
wait_until "키보드가 inStock=true 로 나오지 않음 (inventory 처음 알림·search 소비자 확인)" keyboard_in
arm_out() { [ "$(in_stock "모니터암" "$ARM")" = false ]; }
wait_until "모니터암이 inStock=false 로 나오지 않음" arm_out
[ -z "$(in_stock "모니터암" "$ARM" "&inStockOnly=true")" ] || fail "inStockOnly=true 에 품절 상품이 나옴"
ok "키보드 inStock=true, 모니터암 inStock=false, 품절 제외 시 모니터암 빠짐"

echo "== 22b. 입고 → 몇 초 안에 살 수 있음"
start=$(date +%s)
adjust "$ARM" 3
arm_in() { [ "$(in_stock "모니터암" "$ARM")" = true ]; }
wait_until "입고 뒤 모니터암이 inStock=true 가 되지 않음" arm_in
[ "$(in_stock "모니터암" "$ARM" "&inStockOnly=true")" = true ] || fail "입고 뒤 inStockOnly=true 에 나오지 않음"
ok "$(( $(date +%s) - start ))초 안에 inStock false → true"

echo "== 22c. 0 까지 차감 → 품절"
start=$(date +%s)
adjust "$ARM" -3
wait_until "차감 뒤 모니터암이 inStock=false 가 되지 않음" arm_out
ok "$(( $(date +%s) - start ))초 안에 inStock true → false"

echo "== 22d. 늦게 온 옛 이벤트는 무시"
old_event="{\"productId\":\"$ARM\",\"inStock\":true,\"version\":1,\"occurredAt\":\"2020-01-01T00:00:00Z\"}"
# shellcheck disable=SC2086
printf 'type:StockAvailabilityChanged,id:%s\t%s\t%s\n' "$(cat /proc/sys/kernel/random/uuid 2>/dev/null || uuidgen)" \
  "$ARM" "$old_event" | $KAFKA_EXEC /opt/kafka/bin/kafka-console-producer.sh \
  --bootstrap-server "$KAFKA_BOOTSTRAP" --topic inventory.events \
  --reader-property parse.key=true --reader-property parse.headers=true > /dev/null
sleep 3
[ "$(in_stock "모니터암" "$ARM")" = false ] || fail "옛 이벤트(version 1)로 살 수 있음으로 되돌아감"
ok "옛 이벤트(version 1, inStock=true) 무시, 품절 유지"

echo "시나리오 22 통과"
