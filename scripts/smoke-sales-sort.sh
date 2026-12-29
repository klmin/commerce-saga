#!/usr/bin/env bash
# 시나리오 36. 판매순: 주문이 끝나면 최근 판매 수량이 검색 정렬(sort=sales)에 반영되고, 취소하면 빠진다
# (docs/scenarios/36-sales-sort.md, ADR 0064)
#
# 준비: 인프라(elasticsearch, connect 포함), 주문 Saga 서비스(inventory, point, payment, coupon, order, product), search-service(8089),
#       gateway(8000), product-cdc 커넥터 등록 (Debezium relay 면 order-outbox 등도).
#       order-service 는 ORDER_PRODUCT_SALES_INTERVAL=5s 로 띄운다(기본 5분. 그대로면 TIMEOUT_SECONDS=400)
# 실행: scripts/smoke-sales-sort.sh
#
# 확인하는 것 (시드 1~3 키보드·마우스·허브 중 지금 판매순에서 가장 뒤인 상품으로)
#   36a. 많이 사서 완료하면 판매순 맨 앞으로 온다
#   36b. 늦게 온 옛 이벤트(version 1, 수량 0)를 토픽에 넣어도 순서가 되돌아가지 않는다
#   36c. 그 주문을 취소하면 다시 맨 앞이 아니다
set -euo pipefail
source "$(dirname "$0")/lib/auth.sh"
source "$(dirname "$0")/lib/products.sh"
source "$(dirname "$0")/lib/payment.sh"
export MSYS_NO_PATHCONV=1

GATEWAY_URL=${GATEWAY_URL:-http://localhost:8000}
ORDER_URL=${ORDER_URL:-http://localhost:8081}
COMPOSE_FILE=${COMPOSE_FILE:-infra/docker-compose.yml}
KAFKA_EXEC=${KAFKA_EXEC:-docker compose -f $COMPOSE_FILE exec -T kafka}
KAFKA_BOOTSTRAP=${KAFKA_BOOTSTRAP:-localhost:29092}
TIMEOUT_SECONDS=${TIMEOUT_SECONDS:-60}
QUANTITY=${QUANTITY:-40}   # 앞 시나리오들이 판 수량보다 넉넉히 크게 (시드 재고 100)
USER=$USER1

fail() { echo "FAIL: $*" >&2; exit 1; }
ok() { echo "  ok  $*"; }
field() { grep -oE "\"$1\":\"?[^\",}]*" | head -1 | sed -E "s/\"$1\":\"?//"; }
wait_until() { # 설명 명령...
  local what=$1; shift
  local deadline=$(( $(date +%s) + TIMEOUT_SECONDS ))
  until "$@"; do
    [ "$(date +%s)" -gt "$deadline" ] && fail "${TIMEOUT_SECONDS}초 안에 $what"
    sleep 1
  done
}

# 판매순 상품 id (한 줄에 하나)
by_sales() {
  curl -sf "$GATEWAY_URL/api/search/products?sort=sales&size=100" | grep -oE '\{"id":"[^"]+"' | cut -d'"' -f4
}
is_first() { [ "$(by_sales | head -1)" = "$PRODUCT" ]; }
is_not_first() { local first; first=$(by_sales | head -1); [ -n "$first" ] && [ "$first" != "$PRODUCT" ]; }
status_is() { [ "$(curl -sf "$ORDER_URL/orders/$1" -H "$(auth "$USER")" | field status)" = "$2" ]; }
cancel() { # 주문 id → HTTP 상태
  curl -s -o /dev/null -w '%{http_code}' -X POST "$ORDER_URL/orders/$1/cancel" -H "$(auth "$USER")"
}

seeds_indexed() {
  local ids id
  ids=$(by_sales) || return 1
  for id in "$PRODUCT_KEYBOARD" "$PRODUCT_MOUSE" "$PRODUCT_HUB"; do grep -q "$id" <<< "$ids" || return 1; done
}
wait_until "시드 상품이 검색에 나오지 않음 (search-service·product-cdc 커넥터 확인)" seeds_indexed

PRODUCT=$(by_sales | grep -E "^($PRODUCT_KEYBOARD|$PRODUCT_MOUSE|$PRODUCT_HUB)$" | tail -1)
label="상품 $(product_label "$PRODUCT")"

# 중간에 실패해도 산 재고를 돌려놓는다 (이미 취소했으면 아무 일도 없다)
order=
trap '[ -z "$order" ] || cancel "$order" > /dev/null || true' EXIT

echo "== 36a. $label 을 ${QUANTITY}개 사서 완료 → 판매순 맨 앞"
is_not_first || fail "$label 이 사기 전부터 맨 앞"
order=$(curl -sf -X POST "$ORDER_URL/orders" -H 'Content-Type: application/json' -H "$(auth "$USER")" \
  -d "{\"lines\":[{\"productId\":\"$PRODUCT\",\"quantity\":$QUANTITY,\"unitPrice\":$(seed_price "$PRODUCT")}],\"pointAmount\":0}" \
  | field orderId)
[ -n "$order" ] || fail "주문 실패"
pay_order "$ORDER_URL" "$order" -H "$(auth "$USER")"
wait_until "주문이 COMPLETED 가 되지 않음" status_is "$order" COMPLETED
start=$(date +%s)
wait_until "$label 이 판매순 맨 앞으로 오지 않음 (order-service 로그의 '상품 판매 수량 알림', sales.events 확인)" is_first
ok "주문 완료 $(( $(date +%s) - start ))초 뒤 맨 앞"

echo "== 36b. 늦게 온 옛 이벤트는 무시"
old_event="{\"productId\":\"$PRODUCT\",\"quantity\":0,\"version\":1,\"occurredAt\":\"2020-01-01T00:00:00Z\"}"
# shellcheck disable=SC2086
printf 'type:ProductSalesChanged,id:%s\t%s\t%s\n' "$(cat /proc/sys/kernel/random/uuid 2>/dev/null || uuidgen)" \
  "$PRODUCT" "$old_event" | $KAFKA_EXEC /opt/kafka/bin/kafka-console-producer.sh \
  --bootstrap-server "$KAFKA_BOOTSTRAP" --topic sales.events \
  --reader-property parse.key=true --reader-property parse.headers=true > /dev/null
sleep 3
is_first || fail "옛 이벤트(version 1, 수량 0)로 순서가 되돌아감"
ok "옛 이벤트(version 1, 수량 0) 무시, 맨 앞 유지"

echo "== 36c. 주문 취소 → 판매 수량에서 빠짐"
code=$(cancel "$order")
[ "$code" = 202 ] || fail "취소 요청 → $code (기대 202)"
wait_until "주문이 CANCELLED 가 되지 않음" status_is "$order" CANCELLED
start=$(date +%s)
wait_until "취소한 뒤에도 $label 이 판매순 맨 앞에 남음" is_not_first
ok "취소 $(( $(date +%s) - start ))초 뒤 맨 앞에서 내려감"

echo "시나리오 36 통과"
