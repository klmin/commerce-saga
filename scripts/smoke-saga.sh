#!/usr/bin/env bash
# 주문 Saga 스모크 테스트 (docs/scenarios/00-basic-flow.md, 01-payment-failure-compensation.md)
#
# 준비: 인프라와 네 서비스를 띄운다
#   docker compose -f infra/docker-compose.yml up -d --wait
#   ./gradlew :services:inventory-service:bootRun   (8082)
#   ./gradlew :services:point-service:bootRun       (8083)
#   ./gradlew :services:payment-service:bootRun     (8084)
#   ./gradlew :services:order-service:bootRun       (8081)
# 실행:
#   scripts/smoke-saga.sh
#
# 확인하는 것
#   1. 정상 주문(포인트 일부 사용) -> 결제 대기(AWAITING_PAYMENT) -> 결제 인증 -> COMPLETED (ADR 0043).
#      포인트 차감, 결제 승인, 재고 판매 확정(reserved 원복)
#   2. 품절 상품 포함 주문 -> 409 (주문 전 재고 확인, ADR 0025). 주문을 만들지 않고 함께 주문한 상품 재고도 그대로
#   2b. 마지막 1개를 둘이 동시에 -> 하나 COMPLETED, 하나는 재고 예약 실패로 CANCELLED (확인을 지나도 Saga 가 지킨다)
#   3. 결제 실패 주입 -> (결제 인증) -> 포인트 환불 -> 재고 해제 -> CANCELLED (보상 순서 검증)
# 결제 인증은 화면 대신 lib/payment.sh 의 pay_order 가 보낸다 (주문이 AWAITING_PAYMENT 가 되면)
#   4. 다른 사용자의 주문·결제 조회 -> 404
set -euo pipefail
# access token (ADR 0008). 개발용 시드 사용자 USER1~USER4, 관리자 ADMIN (고정 UUID, lib/users.sh)
source "$(dirname "$0")/lib/auth.sh"
# 시드 상품 고정 UUID (PRODUCT_KEYBOARD 등)
source "$(dirname "$0")/lib/products.sh"
# 결제 대기 주문에 결제 인증 보내기 (pay_order, ADR 0043)
source "$(dirname "$0")/lib/payment.sh"

ORDER_URL=${ORDER_URL:-http://localhost:8081}
INVENTORY_URL=${INVENTORY_URL:-http://localhost:8082}
POINT_URL=${POINT_URL:-http://localhost:8083}
PAYMENT_URL=${PAYMENT_URL:-http://localhost:8084}
TIMEOUT_SECONDS=${TIMEOUT_SECONDS:-20}

# jq 없이 평평한 JSON 에서 첫 번째 값 하나를 꺼낸다 (문자열·숫자·불리언)
field() {
  sed -nE "s/.*\"$1\":\"?([^\",}]*)\"?.*/\1/p" | head -1
}

now_ms() {
  date +%s%3N
}

stock() { curl -sf "$INVENTORY_URL/stocks/$1"; }
points() { curl -sf "$POINT_URL/points/me" -H "$(auth "$1")" | field balance; }
saga() { curl -sf "$ORDER_URL/orders/$2/saga" -H "$(auth "$1")"; }  # userId orderId

place_order() { # userId body
  curl -sf -X POST "$ORDER_URL/orders" -H 'Content-Type: application/json' -H "$(auth "$1")" -d "$2"
}

get_order() { # userId orderId
  curl -sf "$ORDER_URL/orders/$2" -H "$(auth "$1")"
}

set_pg() { # mode
  curl -sf -X PUT "$PAYMENT_URL/admin/payment-faults" -H "$(auth "$ADMIN")" -H 'Content-Type: application/json' \
    -d "{\"mode\":\"$1\",\"delayMillis\":0}" > /dev/null
}

wait_until() { # description command...
  local what=$1 deadline=$(( $(date +%s) + TIMEOUT_SECONDS ))
  shift
  while [ "$(date +%s)" -le "$deadline" ]; do
    if "$@"; then
      return 0
    fi
    sleep 0.1
  done
  echo "FAIL: timeout waiting for $what" >&2
  return 1
}

status_is() { [ "$(get_order "$1" "$2" | field status)" = "$3" ]; }
reserved_is() { [ "$(stock "$1" | field reserved)" = "$2" ]; }

expect_eq() { # name expected actual
  if [ "$2" != "$3" ]; then
    echo "FAIL: $1 expected '$2' but was '$3'" >&2
    exit 1
  fi
  echo "  ok  $1 = $3"
}

# 실패해도 결제 장애 주입을 원래대로 돌려놓는다
trap 'set_pg APPROVE || true' EXIT
set_pg APPROVE

echo "== 1. 정상 주문 (포인트 500 사용) -> COMPLETED"
avail_before=$(stock "$PRODUCT_KEYBOARD" | field available)
reserved_before=$(stock "$PRODUCT_KEYBOARD" | field reserved)
points_before=$(points "$USER1")
start=$(now_ms)
order=$(place_order "$USER1" "{\"lines\":[{\"productId\":\"$PRODUCT_KEYBOARD\",\"quantity\":2,\"unitPrice\":39000}],\"pointAmount\":500}")
order_id=$(echo "$order" | field orderId)
expect_eq "생성 직후 status" PENDING "$(echo "$order" | field status)"
pay_order "$ORDER_URL" "$order_id" -H "$(auth "$USER1")"
wait_until "order COMPLETED" status_is 1 "$order_id" COMPLETED
elapsed=$(( $(now_ms) - start ))
echo "  ok  orderId=$order_id COMPLETED (${elapsed}ms)"
expect_eq "결제 금액" 77500 "$(get_order "$USER1" "$order_id" | field paidAmount)"
expect_eq "포인트 잔액" $(( points_before - 500 )) "$(points "$USER1")"
expect_eq "결제 상태" APPROVED "$(curl -sf "$PAYMENT_URL/payments/orders/$order_id" -H "$(auth "$USER1")" | field status)"
# OrderCompleted 이벤트(코레오그래피)로 예약 재고가 판매 확정되어 reserved 가 원래대로
wait_until "stock confirmed" reserved_is "$PRODUCT_KEYBOARD" "$reserved_before"
expect_eq "상품 1 available" $(( avail_before - 2 )) "$(stock "$PRODUCT_KEYBOARD" | field available)"
expect_eq "Saga 단계" COMPLETED "$(saga "$USER1" "$order_id" | field state)"

echo "== 2. 품절 상품 포함 주문 -> 409 (주문 전 재고 확인, ADR 0025), 주문을 만들지 않음"
avail2_before=$(stock "$PRODUCT_MOUSE" | field available)
oos_body=$(mktemp)
code=$(curl -s -o "$oos_body" -w '%{http_code}' -X POST "$ORDER_URL/orders" -H 'Content-Type: application/json' \
  -H "$(auth "$USER1")" \
  -d "{\"lines\":[{\"productId\":\"$PRODUCT_MOUSE\",\"quantity\":1,\"unitPrice\":25000},{\"productId\":\"$PRODUCT_MONITOR_ARM\",\"quantity\":1,\"unitPrice\":45000}]}")
expect_eq "품절 주문 응답" 409 "$code"
grep -q "\"insufficientStock\":\[{\"productId\":\"$PRODUCT_MONITOR_ARM\",\"requested\":1,\"available\":0}\]" "$oos_body" \
  || { echo "FAIL: 409 본문에 품절 상품이 없음: $(cat "$oos_body")" >&2; exit 1; }
echo "  ok  insufficientStock = [$PRODUCT_MONITOR_ARM 요청 1, 가용 0]"
rm -f "$oos_body"
expect_eq "상품 2 available" "$avail2_before" "$(stock "$PRODUCT_MOUSE" | field available)"

echo "== 2b. 마지막 1개를 둘이 동시에 -> 하나 COMPLETED, 하나는 재고 예약 실패로 CANCELLED (Saga 보상)"
# 주문 전 확인은 둘 다 통과한다(예약은 그 뒤 Kafka 로 일어남). 재고를 지키는 것은 Saga 의 재고 예약(조건부 UPDATE)이다
adjust_stock() { # 상품 id, 증감
  curl -sf -X POST "$INVENTORY_URL/admin/stocks/$1/adjustments" -H "$(auth "$ADMIN")" \
    -H "Idempotency-Key: smoke-saga-2b-$(now_ms)-$RANDOM" -H 'Content-Type: application/json' \
    -d "{\"delta\":$2,\"reason\":\"smoke-saga 2b\"}" > /dev/null
}
last_unit="{\"lines\":[{\"productId\":\"$PRODUCT_MONITOR_ARM\",\"quantity\":1,\"unitPrice\":45000}]}"
raced=false
for attempt in 1 2 3; do
  [ "$(stock "$PRODUCT_MONITOR_ARM" | field available)" = 0 ] || { echo "FAIL: 시드 5 가용이 0 이 아님" >&2; exit 1; }
  adjust_stock "$PRODUCT_MONITOR_ARM" 1
  a=$(mktemp); b=$(mktemp)
  place_order "$USER3" "$last_unit" > "$a" & pa=$!
  place_order "$USER4" "$last_unit" > "$b" & pb=$!
  if wait "$pa" && wait "$pb"; then
    race_a=$(field orderId < "$a"); race_b=$(field orderId < "$b")
    rm -f "$a" "$b"
    raced=true
    break
  fi
  # 드물게 늦은 쪽의 확인이 앞 주문의 예약 뒤에 와서 409 가 된다. 남은 재고를 비우고 다시 시도한다
  wait || true
  rm -f "$a" "$b"
  echo "  ..  $attempt 번째 시도에서 한쪽이 주문 전 확인에서 거절됨, 다시 시도"
  left=$(stock "$PRODUCT_MONITOR_ARM" | field available)
  [ "$left" = 0 ] || adjust_stock "$PRODUCT_MONITOR_ARM" "-$left"
  sleep 2
done
[ "$raced" = true ] || { echo "FAIL: 세 번 모두 두 주문이 동시에 접수되지 않음" >&2; exit 1; }
# 이긴 쪽만 결제 대기까지 간다. 진 쪽은 재고 예약 실패로 끝나 pay_order 가 그냥 돌아온다. 둘을 함께 기다린다
pay_order "$ORDER_URL" "$race_a" -H "$(auth "$USER3")" & pa=$!
pay_order "$ORDER_URL" "$race_b" -H "$(auth "$USER4")" & pb=$!
wait "$pa"; wait "$pb"
terminal() { local s; s=$(get_order "$1" "$2" | field status); [ "$s" = COMPLETED ] || [ "$s" = CANCELLED ]; }
wait_until "race order A terminal" terminal "$USER3" "$race_a"
wait_until "race order B terminal" terminal "$USER4" "$race_b"
statuses="$(get_order "$USER3" "$race_a" | field status) $(get_order "$USER4" "$race_b" | field status)"
case "$statuses" in
  "COMPLETED CANCELLED") loser_user=$USER4; loser=$race_b ;;
  "CANCELLED COMPLETED") loser_user=$USER3; loser=$race_a ;;
  *) echo "FAIL: 하나는 COMPLETED, 하나는 CANCELLED 여야 하는데 $statuses" >&2; exit 1 ;;
esac
expect_eq "진 쪽 cancelReason" "insufficient stock: productId=$PRODUCT_MONITOR_ARM" \
  "$(get_order "$loser_user" "$loser" | field cancelReason)"
expect_eq "시드 5 available (이긴 쪽이 가져감)" 0 "$(stock "$PRODUCT_MONITOR_ARM" | field available)"

echo "== 3. 결제 실패 -> 포인트 환불 -> 재고 해제 -> CANCELLED"
set_pg DECLINE
avail3_before=$(stock "$PRODUCT_HUB" | field available)
reserved3_before=$(stock "$PRODUCT_HUB" | field reserved)
points3_before=$(points "$USER2")
order=$(place_order "$USER2" "{\"lines\":[{\"productId\":\"$PRODUCT_HUB\",\"quantity\":1,\"unitPrice\":18000}],\"pointAmount\":300}")
fail_id=$(echo "$order" | field orderId)
# PG 거절은 결제 인증 뒤 Pay 에서 일어난다
pay_order "$ORDER_URL" "$fail_id" -H "$(auth "$USER2")"
wait_until "order CANCELLED" status_is 2 "$fail_id" CANCELLED
set_pg APPROVE
expect_eq "cancelReason" "declined by PG (fault injection)" "$(get_order "$USER2" "$fail_id" | field cancelReason)"
expect_eq "포인트 잔액(환불)" "$points3_before" "$(points "$USER2")"
expect_eq "상품 3 available(해제)" "$avail3_before" "$(stock "$PRODUCT_HUB" | field available)"
expect_eq "상품 3 reserved(해제)" "$reserved3_before" "$(stock "$PRODUCT_HUB" | field reserved)"
history=$(saga "$USER2" "$fail_id")
# 기록 순서: 결제 인증(PAYMENT_SUBMITTED) -> 결제 실패 -> 포인트 환불 -> 재고 해제
order_of_events=$(echo "$history" | sed 's/.*"history"://' \
  | grep -oE '"event":"(PAYMENT_SUBMITTED|PAYMENT_FAILED|POINT_REFUNDED|STOCK_RELEASED)"' | sed -E 's/"event":"([A-Z_]+)"/\1/' | tr '\n' ' ')
expect_eq "Saga 기록 순서" "PAYMENT_SUBMITTED PAYMENT_FAILED POINT_REFUNDED STOCK_RELEASED " "$order_of_events"
# 기록의 state 는 그 사건 뒤 들어간 단계: POINT_USED -> AWAITING_PAYMENT, PAYMENT_SUBMITTED -> PAYING,
# PAYMENT_FAILED -> REFUNDING_POINT, POINT_REFUNDED -> RELEASING_STOCK, STOCK_RELEASED -> CANCELLED
order_of_steps=$(echo "$history" | sed 's/.*"history"://' | grep -oE '"state":"(AWAITING_PAYMENT|PAYING|REFUNDING_POINT|RELEASING_STOCK|CANCELLED)"' | tr -d '"' | sed 's/state://' | tr '\n' ' ')
expect_eq "Saga 보상 순서" "AWAITING_PAYMENT PAYING REFUNDING_POINT RELEASING_STOCK CANCELLED " "$order_of_steps"

echo "== 4. 다른 사용자의 주문·Saga·결제 조회 -> 404"
expect_eq "user 2 -> user 1 주문" 404 "$(curl -s -o /dev/null -w '%{http_code}' "$ORDER_URL/orders/$order_id" -H "$(auth "$USER2")")"
expect_eq "user 2 -> user 1 Saga" 404 "$(curl -s -o /dev/null -w '%{http_code}' "$ORDER_URL/orders/$order_id/saga" -H "$(auth "$USER2")")"
expect_eq "user 2 -> user 1 결제" 404 "$(curl -s -o /dev/null -w '%{http_code}' "$PAYMENT_URL/payments/orders/$order_id" -H "$(auth "$USER2")")"

echo "PASS (정상 주문 생성 -> COMPLETED ${elapsed}ms)"
