#!/usr/bin/env bash
# 시나리오 24. 쿠폰 사용 단계 (ADR 0028, docs/scenarios/24-coupon.md)
#
# 준비: auth·product·inventory·point·payment·coupon·order-service, gateway(8000) 기동 (Debezium relay 면 커넥터도)
# 실행: scripts/smoke-coupon.sh
#
# 확인하는 것 (실행마다 새 쿠폰을 만든다)
#   24a. 쿠폰 주문 성공: 재고 → 쿠폰 → 포인트 → 결제 대기 → (결제 인증) → 결제. 결제 금액 = 총액 - 할인 - 포인트,
#        내 쿠폰 USED(사용 주문 = 이 주문)
#   24b. 할인액이 쿠폰과 다르면(화면이 오래됨) 주문 전 쿠폰 확인에서 바로 409(couponRejection = DISCOUNT_MISMATCH, ADR 0030).
#        주문은 만들지 않고 쿠폰은 ISSUED 그대로, 재고·포인트 그대로. 맞는 할인액으로 다시 보내면 접수된다.
#        (확인을 건너뛴 경우의 Saga 쿠폰 단계 실패 → 재고 해제 → 취소는 order-service 테스트가 본다)
#   24c. 결제 실패 → 포인트 환불 → 쿠폰 복원 → 재고 해제. 쿠폰은 다시 ISSUED 라 다음 주문에 쓸 수 있다
#   24d. 같은 쿠폰으로 두 주문을 동시에: 하나만 COMPLETED, 다른 하나는 CANCELLED(ALREADY_USED) 또는
#        (앞 주문의 쿠폰 단계가 먼저 끝났으면) 주문 전 확인에서 409(ALREADY_USED). 재고는 하나만큼만 줄어듦
#   24e. 선착순 N 장에 N+2 명이 동시에 받기: 정확히 N 명 201, 나머지 409(soldOut), 관리자 목록의 발급 수 = N
#   24f. 줄 두 개 주문의 한 줄 취소: (줄 금액 - 할인 몫) 만큼 환불, 쿠폰은 USED 그대로.
#        나머지 취소: 남은 금액 환불 + 쿠폰 복원(ISSUED). 환불 합 = 결제 금액 + 포인트
# 현금이 있는 주문은 결제 대기(AWAITING_PAYMENT)에서 멈추므로 lib/payment.sh 의 pay_order 로 결제 인증을 보낸다 (ADR 0043)
set -euo pipefail
source "$(dirname "$0")/lib/auth.sh"
source "$(dirname "$0")/lib/products.sh"
source "$(dirname "$0")/lib/payment.sh"
export MSYS_NO_PATHCONV=1

GATEWAY_URL=${GATEWAY_URL:-http://localhost:8000}
TIMEOUT_SECONDS=${TIMEOUT_SECONDS:-60}
HUB=$PRODUCT_HUB         # 18,000
MOUSE=$PRODUCT_MOUSE     # 25,000
HUB_PRICE=$(seed_price "$HUB")
MOUSE_PRICE=$(seed_price "$MOUSE")
RUN=$(date +%s)

fail() { echo "FAIL: $*" >&2; exit 1; }
ok() { echo "  ok  $*"; }
# 처음 나온 값 (주문 응답은 맨 위 status 가 먼저, 취소 건의 status 가 뒤에 온다)
field() { grep -oE "\"$1\":\"?[^\",}]*" | head -1 | sed -E "s/\"$1\":\"?//"; }
expect_eq() { # name expected actual
  [ "$2" = "$3" ] || fail "$1: 기대 '$2', 실제 '$3'"
  ok "$1 = $3"
}
wait_until() { # 설명 명령...
  local what=$1 deadline=$(( $(date +%s) + TIMEOUT_SECONDS ))
  shift
  until "$@"; do
    [ "$(date +%s)" -le "$deadline" ] || fail "${TIMEOUT_SECONDS}초 안에 $what"
    sleep 0.5
  done
}
iso() { date -u -d "$1" +%Y-%m-%dT%H:%M:%SZ; }

create_coupon() { # 이름 할인액 최소주문금액 수량 → couponId
  curl -sf -X POST "$GATEWAY_URL/api/admin/coupons" -H "$(auth "$ADMIN")" -H 'Content-Type: application/json' \
    -d "{\"name\":\"$1\",\"discountAmount\":$2,\"minOrderAmount\":$3,\"totalQuantity\":$4,\"issueEndsAt\":\"$(iso '+1 hour')\",\"expiresAt\":\"$(iso '+1 day')\"}" \
    | field id
}
claim() { # userId couponId → "HTTP상태 본문"
  curl -s -w ' %{http_code}' -X POST "$GATEWAY_URL/api/coupons/$2/claim" -H "$(auth "$1")"
}
claim_id() { # userId couponId → userCouponId (201·200)
  local out
  out=$(claim "$1" "$2")
  case "${out##* }" in 200|201) echo "${out% *}" | field id ;; *) fail "쿠폰 받기 → ${out##* }" ;; esac
}
my_coupon() { # userId userCouponId 필드
  curl -sf "$GATEWAY_URL/api/coupons/mine" -H "$(auth "$1")" | grep -oE '\{[^}]*\}' | grep "\"id\":\"$2\"" | field "$3"
}
admin_coupon() { # couponId 필드
  curl -sf "$GATEWAY_URL/api/admin/coupons" -H "$(auth "$ADMIN")" | grep -oE '\{[^}]*\}' | grep "\"id\":\"$1\"" | field "$2"
}
# 주문: userId 줄JSON pointAmount userCouponId couponDiscount → orderId
place() {
  curl -sf -X POST "$GATEWAY_URL/api/orders" -H "$(auth "$1")" -H 'Content-Type: application/json' \
    -d "{\"lines\":[$2],\"pointAmount\":$3,\"userCouponId\":\"$4\",\"couponDiscount\":$5}" | field orderId
}
# 주문 응답 그대로: userId 줄JSON pointAmount userCouponId couponDiscount → "본문 HTTP상태"
place_raw() {
  curl -s -w ' %{http_code}' -X POST "$GATEWAY_URL/api/orders" -H "$(auth "$1")" -H 'Content-Type: application/json' \
    -d "{\"lines\":[$2],\"pointAmount\":$3,\"userCouponId\":\"$4\",\"couponDiscount\":$5}"
}
pay() { pay_order "$GATEWAY_URL/api" "$2" -H "$(auth "$1")"; }   # userId orderId
line() { echo "{\"productId\":\"$1\",\"quantity\":$2,\"unitPrice\":$3}"; }
order_json() { # userId orderId. 조회가 일시 실패(429 등)하면 몇 번 다시 (빈 값으로 상태를 잘못 읽지 않게)
  local i out
  for i in 1 2 3 4 5; do
    out=$(curl -sf "$GATEWAY_URL/api/orders/$2" -H "$(auth "$1")") && { echo "$out"; return 0; }
    sleep 0.5
  done
  return 1
}
status_is() { [ "$(order_json "$1" "$2" | field status)" = "$3" ]; }
saga_states() { # userId orderId → 지난 단계 (중복 없이)
  curl -sf "$GATEWAY_URL/api/orders/$2/saga" -H "$(auth "$1")" | sed 's/.*"history"://' \
    | grep -oE '"state":"[A-Z_]+"' | sed -E 's/"state":"([A-Z_]+)"/\1/' | uniq | tr '\n' ' '
}
points() { curl -sf "$GATEWAY_URL/api/points/me" -H "$(auth "$1")" | field balance; }
available() { curl -sf "$GATEWAY_URL/api/stocks/$1" | field available; }
set_pg() { # mode
  curl -sf -X PUT "$GATEWAY_URL/api/admin/payment-faults" -H "$(auth "$ADMIN")" -H 'Content-Type: application/json' \
    -d "{\"mode\":\"$1\",\"delayMillis\":0}" > /dev/null
}
trap 'set_pg APPROVE || true' EXIT
set_pg APPROVE

echo "== 24a. 쿠폰 주문 성공: 재고 → 쿠폰 → 포인트 → 결제"
c3000=$(create_coupon "시나리오24-3000-$RUN" 3000 20000 10)
[ -n "$c3000" ] || fail "쿠폰 만들기 실패"
uc=$(claim_id "$USER1" "$c3000")
expect_eq "받은 쿠폰 상태" ISSUED "$(my_coupon "$USER1" "$uc" status)"
points_before=$(points "$USER1")
order_a=$(place "$USER1" "$(line "$MOUSE" 1 "$MOUSE_PRICE")" 1000 "$uc" 3000)
pay "$USER1" "$order_a"
wait_until "주문 COMPLETED" status_is "$USER1" "$order_a" COMPLETED
json=$(order_json "$USER1" "$order_a")
expect_eq "할인액" 3000 "$(echo "$json" | field couponDiscount)"
expect_eq "결제 금액 (총액 - 할인 - 포인트)" "$((MOUSE_PRICE - 3000 - 1000))" "$(echo "$json" | field paidAmount)"
expect_eq "Saga 단계" "RESERVING_STOCK USING_COUPON USING_POINT AWAITING_PAYMENT PAYING COMPLETED " "$(saga_states "$USER1" "$order_a")"
expect_eq "쿠폰 상태" USED "$(my_coupon "$USER1" "$uc" status)"
expect_eq "쿠폰 사용 주문" "$order_a" "$(my_coupon "$USER1" "$uc" usedOrderId)"
expect_eq "포인트" "$((points_before - 1000))" "$(points "$USER1")"

echo "== 24b. 할인액 불일치 → 주문 전 쿠폰 확인에서 409, 주문·쿠폰·재고·포인트 그대로"
uc2=$(claim_id "$USER2" "$c3000")
avail_before=$(available "$MOUSE")
points_before=$(points "$USER2")
out=$(place_raw "$USER2" "$(line "$MOUSE" 1 "$MOUSE_PRICE")" 500 "$uc2" 2500)
expect_eq "응답" 409 "${out##* }"
expect_eq "쿠폰 거절 사유" DISCOUNT_MISMATCH "$(echo "${out% *}" | field couponRejection)"
expect_eq "주문 id 없음" "" "$(echo "${out% *}" | field orderId)"
expect_eq "쿠폰 상태" ISSUED "$(my_coupon "$USER2" "$uc2" status)"
expect_eq "가용 재고" "$avail_before" "$(available "$MOUSE")"
expect_eq "포인트" "$points_before" "$(points "$USER2")"

echo "== 24c. 결제 실패 → 포인트 환불 → 쿠폰 복원 → 재고 해제"
set_pg DECLINE
order_c=$(place "$USER2" "$(line "$MOUSE" 1 "$MOUSE_PRICE")" 500 "$uc2" 3000)
pay "$USER2" "$order_c"
wait_until "주문 CANCELLED" status_is "$USER2" "$order_c" CANCELLED
set_pg APPROVE
expect_eq "Saga 단계" "RESERVING_STOCK USING_COUPON USING_POINT AWAITING_PAYMENT PAYING REFUNDING_POINT RESTORING_COUPON RELEASING_STOCK CANCELLED " \
  "$(saga_states "$USER2" "$order_c")"
expect_eq "쿠폰 상태 (복원)" ISSUED "$(my_coupon "$USER2" "$uc2" status)"
expect_eq "포인트 원복" "$points_before" "$(points "$USER2")"
expect_eq "가용 재고 원복" "$avail_before" "$(available "$MOUSE")"
# 돌려받은 쿠폰으로 다시 주문할 수 있다
order_c2=$(place "$USER2" "$(line "$MOUSE" 1 "$MOUSE_PRICE")" 0 "$uc2" 3000)
pay "$USER2" "$order_c2"
wait_until "복원한 쿠폰으로 주문 COMPLETED" status_is "$USER2" "$order_c2" COMPLETED
ok "복원한 쿠폰으로 다시 주문 완료"

echo "== 24d. 같은 쿠폰으로 두 주문 동시에 → 하나만 완료, 다른 하나는 ALREADY_USED(취소 또는 409)"
uc3=$(claim_id "$USER3" "$c3000")
avail_before=$(available "$HUB")
tmp=$(mktemp -d)
place_raw "$USER3" "$(line "$HUB" 2 "$HUB_PRICE")" 0 "$uc3" 3000 > "$tmp/1" &
place_raw "$USER3" "$(line "$HUB" 2 "$HUB_PRICE")" 0 "$uc3" 3000 > "$tmp/2" &
wait
r1=$(cat "$tmp/1"); r2=$(cat "$tmp/2"); rm -rf "$tmp"
created=()
for r in "$r1" "$r2"; do
  case "${r##* }" in
    201) created+=("$(echo "${r% *}" | field orderId)") ;;
    409) expect_eq "주문 전 확인에서 거절된 주문의 사유" ALREADY_USED "$(echo "${r% *}" | field couponRejection)" ;;
    *) fail "주문 응답 ${r##* }: ${r% *}" ;;
  esac
done
[ "${#created[@]}" -ge 1 ] || fail "두 주문이 모두 409"
# 쿠폰 단계에서 진 주문은 결제 대기 전에 취소되어 pay 가 그냥 돌아온다. 접수된 주문을 함께 결제한다
pids=()
for o in "${created[@]}"; do pay "$USER3" "$o" & pids+=($!); done
for p in "${pids[@]}"; do wait "$p"; done
# 끝난 상태를 직접 확인한다(조회가 일시 실패해 빈 값이면 "PENDING 아님"으로 잘못 끝나지 않게)
finished() {
  local o s
  for o in "${created[@]}"; do
    s=$(order_json "$USER3" "$o" | field status)
    [ "$s" = COMPLETED ] || [ "$s" = CANCELLED ] || return 1
  done
}
wait_until "접수된 주문이 끝남" finished
completed=0
for o in "${created[@]}"; do
  if status_is "$USER3" "$o" COMPLETED; then
    completed=$((completed + 1))
    expect_eq "쿠폰 사용 주문" "$o" "$(my_coupon "$USER3" "$uc3" usedOrderId)"
  else
    expect_eq "취소된 주문의 사유" ALREADY_USED "$(order_json "$USER3" "$o" | field cancelReason)"
  fi
done
expect_eq "완료된 주문 수" 1 "$completed"
ok "접수 ${#created[@]}건 (409 $((2 - ${#created[@]}))건)"
expect_eq "가용 재고 (완료된 주문만큼)" "$((avail_before - 2))" "$(available "$HUB")"

echo "== 24e. 선착순 3 장에 5 명이 동시에 받기 → 정확히 3 장"
limited=$(create_coupon "시나리오24-선착순-$RUN" 1000 0 3)
tmp=$(mktemp -d)
i=0
for u in "$USER1" "$USER2" "$USER3" "$USER4" "$ADMIN"; do
  i=$((i + 1))
  ( out=$(claim "$u" "$limited"); echo "${out##* }" > "$tmp/$i" ) &
done
wait
codes=$(cat "$tmp"/* | sort | tr '\n' ' '); rm -rf "$tmp"
expect_eq "받기 응답" "201 201 201 409 409 " "$codes"
expect_eq "발급 수" 3 "$(admin_coupon "$limited" issuedQuantity)"

echo "== 24f. 부분 취소는 몫만큼 덜 환불·쿠폰 그대로, 나머지 취소에서 쿠폰 복원"
c5000=$(create_coupon "시나리오24-5000-$RUN" 5000 0 10)
uc4=$(claim_id "$USER1" "$c5000")
points_before=$(points "$USER1")
# 허브 18,000 + 마우스 25,000 = 43,000, 할인 5,000 → 몫 2,093 / 2,907 (최대 나머지), 포인트 2,000 → 결제 36,000
order_f=$(place "$USER1" "$(line "$HUB" 1 "$HUB_PRICE"),$(line "$MOUSE" 1 "$MOUSE_PRICE")" 2000 "$uc4" 5000)
pay "$USER1" "$order_f"
wait_until "주문 COMPLETED" status_is "$USER1" "$order_f" COMPLETED
json=$(order_json "$USER1" "$order_f")
hub_share=$(echo "$json" | grep -oE '\{[^}]*\}' | grep "\"productId\":\"$HUB\"" | field discountShare)
mouse_share=$(echo "$json" | grep -oE '\{[^}]*\}' | grep "\"productId\":\"$MOUSE\"" | field discountShare)
expect_eq "할인 몫 합" 5000 "$((hub_share + mouse_share))"
expect_eq "허브 할인 몫" 2093 "$hub_share"
paid=$(echo "$json" | field paidAmount)
expect_eq "결제 금액" 36000 "$paid"

code=$(curl -s -o /dev/null -w '%{http_code}' -X POST "$GATEWAY_URL/api/orders/$order_f/cancellations" \
  -H "$(auth "$USER1")" -H 'Content-Type: application/json' -d "{\"productIds\":[\"$HUB\"],\"reason\":\"시나리오 24\"}")
expect_eq "한 줄 취소 요청" 202 "$code"
# 요청 트랜잭션에서 Saga 가 부분 취소 단계로 들어가므로, 다시 COMPLETED 면 이 취소 건이 끝났다
saga_state() { curl -sf "$GATEWAY_URL/api/orders/$2/saga" -H "$(auth "$1")" | field state; }
partial_done() { [ "$(saga_state "$USER1" "$order_f")" = COMPLETED ]; }
wait_until "한 줄 취소 끝" partial_done
expect_eq "한 줄 취소 현금 환불 (18,000 - 몫)" "$((HUB_PRICE - hub_share))" "$(order_json "$USER1" "$order_f" | field refundAmount)"
expect_eq "주문 상태" COMPLETED "$(order_json "$USER1" "$order_f" | field status)"
expect_eq "쿠폰 상태 (부분 취소는 그대로)" USED "$(my_coupon "$USER1" "$uc4" status)"

expect_eq "나머지 취소 요청" 202 "$(curl -s -o /dev/null -w '%{http_code}' -X POST "$GATEWAY_URL/api/orders/$order_f/cancel" -H "$(auth "$USER1")")"
wait_until "주문 CANCELLED" status_is "$USER1" "$order_f" CANCELLED
expect_eq "쿠폰 상태 (복원)" ISSUED "$(my_coupon "$USER1" "$uc4" status)"
expect_eq "포인트 원복" "$points_before" "$(points "$USER1")"
refunds=$(order_json "$USER1" "$order_f" | grep -oE '"refundAmount":[0-9]+' | sed 's/.*://' | awk '{s += $1} END {print s}')
expect_eq "현금 환불 합 = 결제 금액" "$paid" "$refunds"
case "$(saga_states "$USER1" "$order_f")" in
  *PARTIAL_REFUNDING_POINT\ PARTIAL_RESTORING_COUPON\ PARTIAL_RETURNING_STOCK\ CANCELLED*) ok "나머지 취소 단계에 쿠폰 복원" ;;
  *) fail "나머지 취소 단계에 PARTIAL_RESTORING_COUPON 이 없음: $(saga_states "$USER1" "$order_f")" ;;
esac

echo "PASS: 시나리오 24 쿠폰 사용 단계 24a~24f"
