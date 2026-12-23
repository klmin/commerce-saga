#!/usr/bin/env bash
# 시나리오 30. 환불 상태 (ADR 0045, docs/scenarios/30-refund-status.md)
#
# 준비: 인프라와 네 서비스(inventory 8082, point 8083, payment 8084, order 8081)를 띄운다 (smoke-saga.sh 와 같음)
# 실행: scripts/smoke-refund-status.sh
#
# 확인하는 것
#   30a. PG 가 환불을 거절해도 주문 취소·포인트·재고는 끝나고, 주문의 환불 상태는 FAILED.
#        거절이 이어지는 동안 재시도하면 다시 FAILED, 원인을 없애고 재시도하면 REFUNDED. 끝난 환불은 다시 시도할 것이 없다(retried 0)
#   30b. 재시도는 관리자만 (일반 사용자 403)
#   30c. 결제 중 취소(통째 환불): 취소 건 없이(cancellationId null) 결제 금액 전부가 REFUNDED
set -euo pipefail
# access token (ADR 0008). 개발용 시드 사용자 USER1~USER4, 관리자 ADMIN (고정 UUID, lib/users.sh)
source "$(dirname "$0")/lib/auth.sh"
# JSON 값 하나 꺼내기 (field)
source "$(dirname "$0")/lib/json.sh"
# 시드 상품 고정 UUID (PRODUCT_KEYBOARD 등)
source "$(dirname "$0")/lib/products.sh"
# 결제 대기 주문에 결제 인증 보내기 (pay_order)
source "$(dirname "$0")/lib/payment.sh"

ORDER_URL=${ORDER_URL:-http://localhost:8081}
INVENTORY_URL=${INVENTORY_URL:-http://localhost:8082}
POINT_URL=${POINT_URL:-http://localhost:8083}
PAYMENT_URL=${PAYMENT_URL:-http://localhost:8084}
# 환불은 결제 보정(PAYMENT_RECONCILE_INTERVAL, 기본 10초)이 PG 를 부른 뒤에 끝난다
TIMEOUT_SECONDS=${TIMEOUT_SECONDS:-60}
# 결제 응답을 늦춰 "결제 중"에 취소한다. PG 클라이언트 타임아웃(3s)보다 짧아야 승인으로 끝난다
PG_DELAY_MILLIS=${PG_DELAY_MILLIS:-2000}
USER=$USER2
PRODUCT=$PRODUCT_MOUSE
PRICE=$(seed_price "$PRODUCT")

fail() { echo "FAIL: $*" >&2; exit 1; }
expect_eq() { # name expected actual
  [ "$2" = "$3" ] || fail "$1 expected '$2' but was '$3'"
  echo "  ok  $1 = $3"
}
wait_until() { # description command...
  local what=$1 deadline=$(( $(date +%s) + TIMEOUT_SECONDS ))
  shift
  until "$@"; do
    [ "$(date +%s)" -le "$deadline" ] || fail "timeout waiting for $what"
    sleep 0.2
  done
}

available() { curl -sf "$INVENTORY_URL/stocks/$PRODUCT" | field available; }
points() { curl -sf "$POINT_URL/points/me" -H "$(auth "$USER")" | field balance; }
order_json() { curl -sf "$ORDER_URL/orders/$1" -H "$(auth "$USER")"; }
# 주문 응답의 환불 목록에서 처음 환불의 값 (주문마다 환불 하나만 만든다)
refund() { order_json "$1" | sed 's/.*"refunds"://' | field "$2"; }   # orderId name
place() { # pointAmount → orderId
  curl -sf -X POST "$ORDER_URL/orders" -H 'Content-Type: application/json' -H "$(auth "$USER")" \
    -d "{\"lines\":[{\"productId\":\"$PRODUCT\",\"quantity\":1,\"unitPrice\":$PRICE}],\"pointAmount\":$1}" \
    | field orderId
}
cancel() { # orderId → HTTP 상태
  curl -s -o /dev/null -w '%{http_code}' -X POST "$ORDER_URL/orders/$1/cancel" -H "$(auth "$USER")"
}
retry_refund() { # orderId → 다시 대기로 돌린 환불 수
  curl -sf -X POST "$PAYMENT_URL/admin/payments/$1/refunds/retry" -H "$(auth "$ADMIN")" | field retried
}
set_pg() { # mode delayMillis rejectRefund
  curl -sf -X PUT "$PAYMENT_URL/admin/payment-faults" -H "$(auth "$ADMIN")" -H 'Content-Type: application/json' \
    -d "{\"mode\":\"$1\",\"delayMillis\":$2,\"rejectRefund\":$3}" > /dev/null
}
status_is() { [ "$(order_json "$1" | field status)" = "$2" ]; }
refund_is() { [ "$(refund "$1" status)" = "$2" ]; }
saga_state_is() { [ "$(curl -sf "$ORDER_URL/orders/$1/saga" -H "$(auth "$USER")" | field state)" = "$2" ]; }
# 재시도 뒤 새로 난 실패 (앞 실패와 갱신 시각이 다르다)
failed_again() { [ "$(refund "$1" updatedAt)" != "$2" ] && refund_is "$1" FAILED; }

trap 'set_pg APPROVE 0 false || true' EXIT
set_pg APPROVE 0 false

echo "== 30a. PG 가 환불을 거절 → 취소는 끝나고 환불만 FAILED → 재시도 → REFUNDED"
available_before=$(available)
points_before=$(points)
order_a=$(place 300)
pay_order "$ORDER_URL" "$order_a" -H "$(auth "$USER")"
wait_until "주문 COMPLETED" status_is "$order_a" COMPLETED
expect_eq "취소 전 환불 없음" "" "$(refund "$order_a" status)"

set_pg APPROVE 0 true
expect_eq "취소 요청" 202 "$(cancel "$order_a")"
wait_until "주문 CANCELLED" status_is "$order_a" CANCELLED
wait_until "환불 FAILED" refund_is "$order_a" FAILED
echo "  ok  환불 = FAILED"
expect_eq "환불 금액" "$((PRICE - 300))" "$(refund "$order_a" amount)"
expect_eq "취소 건의 환불 상태" FAILED "$(order_json "$order_a" | field refundStatus)"
expect_eq "포인트 원복" "$points_before" "$(points)"
expect_eq "가용 재고 원복" "$available_before" "$(available)"

failed_at=$(refund "$order_a" updatedAt)
expect_eq "거절이 이어지는 중 재시도" 1 "$(retry_refund "$order_a")"
wait_until "다시 환불 FAILED" failed_again "$order_a" "$failed_at"
echo "  ok  다시 거절 = FAILED"

set_pg APPROVE 0 false
echo "== 30b. 재시도는 관리자만"
expect_eq "일반 사용자 재시도" 403 \
  "$(curl -s -o /dev/null -w '%{http_code}' -X POST "$PAYMENT_URL/admin/payments/$order_a/refunds/retry" -H "$(auth "$USER")")"
expect_eq "환불 그대로" FAILED "$(refund "$order_a" status)"

expect_eq "원인을 없앤 뒤 재시도" 1 "$(retry_refund "$order_a")"
wait_until "환불 REFUNDED" refund_is "$order_a" REFUNDED
echo "  ok  환불 = REFUNDED"
expect_eq "취소 건의 환불 상태" REFUNDED "$(order_json "$order_a" | field refundStatus)"
expect_eq "끝난 환불 재시도" 0 "$(retry_refund "$order_a")"
expect_eq "주문 상태 그대로" CANCELLED "$(order_json "$order_a" | field status)"

echo "== 30c. 결제 중 취소 → 통째 환불 REFUNDED"
set_pg DELAY "$PG_DELAY_MILLIS" false
order_c=$(place 0)
pay_order "$ORDER_URL" "$order_c" -H "$(auth "$USER")"
wait_until "Saga PAYING" saga_state_is "$order_c" PAYING
expect_eq "결제 중 취소 요청" 202 "$(cancel "$order_c")"
set_pg APPROVE 0 false
wait_until "주문 CANCELLED" status_is "$order_c" CANCELLED
wait_until "환불 REFUNDED" refund_is "$order_c" REFUNDED
echo "  ok  환불 = REFUNDED"
expect_eq "취소 건 없음(통째 환불)" null "$(refund "$order_c" cancellationId)"
expect_eq "환불 금액" "$PRICE" "$(refund "$order_c" amount)"

echo "PASS: 환불 상태 시나리오 30a·30b·30c"
