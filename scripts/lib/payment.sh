# shellcheck shell=bash
# 결제 인증 (ADR 0043). 현금(paidAmount)이 있는 주문의 Saga 는 재고·쿠폰·포인트를 잡은 뒤 AWAITING_PAYMENT 에서
# 사용자의 결제 인증을 기다린다. 화면이 결제창(토스) 뒤에 하는 일, 곧 POST /orders/{id}/payment 를 스크립트가 대신 한다.
# 가짜 PG 는 paymentKey 를 거래 id 로 쓸 뿐이라 아무 값이나 된다(여기서는 test-<주문 id>).
#
#   source "$(dirname "$0")/lib/payment.sh"
#   pay_order "$ORDER_URL" "$id" -H "$(auth "$USER1")"                 # order-service 에 직접
#   pay_order "$GATEWAY_URL/api" "$id" -H "$(auth "$USER1")"           # Gateway 경유 (bearer)
#   pay_order "$BASE_URL/api" "$id" -b "$jar" -c "$jar" -H "X-XSRF-TOKEN: $xsrf"   # 화면처럼 BFF 세션 쿠키로
#   pay_order "$ORDER_URL" "$id" -H "$(auth "$USER1")" &                # 여러 주문을 한꺼번에: 백그라운드로 띄우고 wait
#
# pay_order 기준주소 주문id [curl 옵션...]
#   Saga 를 PAY_INTERVAL(기본 0.2초)마다 보다가 AWAITING_PAYMENT 가 되면 주문의 paidAmount 로 결제 인증을 보낸다.
#   202(접수)·200(같은 paymentKey 로 이미 접수)이면 0.
#   Saga 가 결제 대기 전에 끝났거나(재고 예약 실패 등 보상·취소) 이미 지나갔으면(현금 0 은 건너뜀, 이미 결제함) 보내지 않고 0.
#   그래서 결제까지 갈지 모르는 주문에 불러도 된다.
#   기다리는 시간(PAY_TIMEOUT_SECONDS, 기본 TIMEOUT_SECONDS 또는 20초) 안에 결제 대기가 안 되거나
#   예상 밖 응답(409 등)이면 stderr 에 FAIL 을 쓰고 1.
#   curl 옵션은 모든 요청(Saga·주문 조회, 결제 인증)에 붙는다. 기준주소는 order-service 의 /orders 앞까지
#   (직접이면 http://localhost:8081, Gateway 면 .../api)
#
# pay_request 기준주소 주문id 금액 [curl 옵션...]  → "HTTP상태 본문" 한 줄
#   결제 인증 한 번(paymentKey = test-<주문 id>). 상태를 직접 확인하는 경우(취소된 주문에 결제 → 409 등)에 쓴다
#
# Gateway 의 사용자별 rate limit 에 걸린 요청(429)은 서비스에 가기 전에 거절된 것이라 기다렸다 다시 보낸다.
# jq 없이 평평한 JSON 에서 처음 나온 값을 꺼낸다 (Saga 응답의 첫 state 는 지금 단계, history 는 그 뒤에 온다)

# 조회 간격. CI 의 사용자별 rate limit(초당 5건, e2e.yml·k8s.yml)을 폴링이 다 쓰지 않게 초당 2건
PAY_INTERVAL=${PAY_INTERVAL:-0.5}
PAY_RETRIES_429=${PAY_RETRIES_429:-30}

_pay_field() { # 이름 (stdin JSON) → 처음 나온 값. 없으면 빈 문자열 (set -e·pipefail 에서도 실패로 끝나지 않는다)
  { grep -oE "\"$1\":\"?[^\",}]*" || true; } | head -1 | sed -E "s/\"$1\":\"?//"
}

# GET 본문. 2xx 가 아니거나(429·5xx) 연결이 안 되면 빈 문자열 → 부르는 쪽이 다음 차례에 다시 본다
_pay_get() { # url [curl 옵션...]
  local url=$1 out code
  shift
  out=$(curl -s -w '\n%{http_code}' "$@" "$url") || return 0
  code=${out##*$'\n'}
  if [[ $code == 2* ]]; then printf '%s' "${out%$'\n'*}"; fi
  return 0
}

pay_request() { # 기준주소 주문id 금액 [curl 옵션...] → "HTTP상태 본문"
  local base=${1%/} id=$2 amount=$3 out code i
  shift 3
  for ((i = 1; i <= PAY_RETRIES_429; i++)); do
    out=$(curl -s -w '\n%{http_code}' -X POST "$base/orders/$id/payment" "$@" -H 'Content-Type: application/json' \
      -d "{\"paymentKey\":\"test-$id\",\"amount\":$amount}") || out=$'\n000'
    code=${out##*$'\n'}
    [ "$code" = 429 ] || break
    sleep 1
  done
  out=${out%$'\n'*}
  printf '%s %s\n' "$code" "${out//$'\n'/ }"
}

pay_order() { # 기준주소 주문id [curl 옵션...]
  local base=${1%/} id=$2 deadline state amount res
  shift 2
  deadline=$(( $(date +%s) + ${PAY_TIMEOUT_SECONDS:-${TIMEOUT_SECONDS:-20}} ))
  while :; do
    state=$(_pay_get "$base/orders/$id/saga" "$@" | _pay_field state)
    case "$state" in
      AWAITING_PAYMENT) break ;;
      # 아직 결제 대기 앞 단계(또는 조회 실패·429): 다시 본다
      ""|RESERVING_STOCK|USING_COUPON|USING_POINT) ;;
      # 결제 대기를 지났거나(현금 0 이면 건너뜀) 끝남·보상 중: 낼 결제가 없다
      *) return 0 ;;
    esac
    if [ "$(date +%s)" -gt "$deadline" ]; then
      echo "FAIL: 주문 …${id: -8} 이 결제 대기(AWAITING_PAYMENT)가 안 됨 (마지막 Saga 단계: ${state:-조회 실패})" >&2
      return 1
    fi
    sleep "$PAY_INTERVAL"
  done
  # 결제할 금액 = 주문의 현금 (서버가 주문 금액과 같은지 확인한다)
  amount=
  while [ -z "$amount" ]; do
    amount=$(_pay_get "$base/orders/$id" "$@" | _pay_field paidAmount)
    [ -n "$amount" ] && break
    if [ "$(date +%s)" -gt "$deadline" ]; then
      echo "FAIL: 주문 …${id: -8} 의 결제 금액(paidAmount)을 읽지 못함" >&2
      return 1
    fi
    sleep "$PAY_INTERVAL"
  done
  res=$(pay_request "$base" "$id" "$amount" "$@")
  case "${res%% *}" in
    200|202) return 0 ;;
    *)
      echo "FAIL: 주문 …${id: -8} 결제 인증 → ${res%% *} (기대 202·200): ${res#* }" >&2
      return 1
      ;;
  esac
}
