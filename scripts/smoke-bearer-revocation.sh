#!/usr/bin/env bash
# 시나리오 28. 기기를 로그아웃하면 그 로그인의 Bearer 토큰도 바로 끊긴다 (후속 24, ADR 0038)
#
#   (a) 새 사용자로 기기 둘(phone·laptop)에 스크립트 클라이언트로 로그인해 Bearer 토큰을 받는다. 둘 다 API 200
#   (b) laptop 의 기기 화면 API 로 phone 을 로그아웃 → phone 의 토큰은 바로 401(invalid_token). laptop 은 200
#   (c) 화면(BFF 세션)으로도 로그인(browser) → laptop 에서 "다른 기기 모두 로그아웃" → browser 세션 401, laptop 200
#
#   BASE_URL=http://localhost AUTH_URL=http://auth.localhost bash scripts/smoke-bearer-revocation.sh
#
# 사용자는 매번 새로 가입한다(다른 시나리오가 쓰는 시드 사용자의 로그인을 끝내지 않게). 비밀번호는 로컬 개발용 값
set -euo pipefail
source "$(dirname "$0")/lib/auth.sh"
source "$(dirname "$0")/lib/bff.sh"

BASE_URL=${BASE_URL:?BASE_URL 이 필요하다 (화면·Gateway 주소, 예: http://localhost)}
BASE_URL=${BASE_URL%/}
AUTH_URL=${AUTH_URL%/}
PASSWORD=${PASSWORD:-bearer-pass-1}
# 아이디 규칙: 소문자·숫자·_ 4~30자
LOGIN_ID=${LOGIN_ID:-bearer_$(date +%s)_$RANDOM}

work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
phone="$work/phone" laptop="$work/laptop" browser="$work/browser"

fail() { echo "FAIL: $*" >&2; exit 1; }
ok() { echo "  ok  $*"; }

# 내 주문 목록: 로그인해야 하는 가장 가벼운 API
bearer_status() { # token
  curl -s -o /dev/null -w '%{http_code}' -H "Authorization: Bearer $1" "$BASE_URL/api/orders"
}
session_status() { # jar
  curl -s -o /dev/null -w '%{http_code}' -b "$1" -H 'Accept: application/json' "$BASE_URL/api/orders"
}
expect() { # 설명 기대 실제
  [ "$3" = "$2" ] || fail "$1 → $3 (기대 $2)"
  ok "$1 → $3"
}

# 기기 화면(인증 화면 SPA)이 하듯 SSO 세션 쿠키 + CSRF 헤더로 기기 API 를 부른다
devices() { # jar method [path]
  local jar=$1 method=$2 path=${3:-} csrf header token
  if [ "$method" = GET ]; then
    curl -s -b "$jar" -c "$jar" "$AUTH_URL/sessions$path"
    return
  fi
  csrf=$(curl -s -b "$jar" -c "$jar" "$AUTH_URL/csrf")
  header=$(printf '%s' "$csrf" | jq -r .headerName)
  token=$(printf '%s' "$csrf" | jq -r .token)
  curl -s -o /dev/null -w '%{http_code}' -X "$method" -b "$jar" -c "$jar" -H "$header: $token" "$AUTH_URL/sessions$path"
}

echo "== 28a. 새 사용자 $LOGIN_ID 로 기기 둘(Bearer)"
signup_user "$LOGIN_ID" "$PASSWORD" || fail "가입"
phone_token=$(user_token_in "$phone" "$LOGIN_ID" "$PASSWORD") || fail "phone 로그인"
laptop_token=$(user_token_in "$laptop" "$LOGIN_ID" "$PASSWORD") || fail "laptop 로그인"
expect "phone Bearer" 200 "$(bearer_status "$phone_token")"
expect "laptop Bearer" 200 "$(bearer_status "$laptop_token")"

echo "== 28b. laptop 에서 phone 로그아웃 → phone 의 토큰만 바로 401"
# phone 의 기기 id 는 phone 자신이 본 "지금 기기". 가입도 로그인 기기 하나를 남기므로 laptop 에서는 고르지 않는다
phone_id=$(devices "$phone" GET | jq -r '.[] | select(.current) | .id')
[ -n "$phone_id" ] || fail "phone 의 기기 id 를 읽지 못했다: $(devices "$phone" GET)"
expect "DELETE /sessions/{phone}" 204 "$(devices "$laptop" DELETE "/$phone_id")"
# 기다리지 않는다: Back-Channel 알림은 로그아웃 요청 안에서 보낸다(ADR 0034)
headers=$(curl -s -o /dev/null -D - -H "Authorization: Bearer $phone_token" "$BASE_URL/api/orders" | tr -d '\r')
code=$(printf '%s' "$headers" | sed -nE '1s/^HTTP\/[0-9.]+ ([0-9]+).*/\1/p')
expect "phone Bearer (로그아웃한 기기)" 401 "$code"
printf '%s' "$headers" | grep -qi '^www-authenticate:.*invalid_token' || fail "401 에 invalid_token 이 없다: $headers"
ok "WWW-Authenticate: invalid_token"
expect "laptop Bearer (그대로)" 200 "$(bearer_status "$laptop_token")"

echo "== 28c. 화면(BFF 세션) 로그인 → laptop 에서 다른 기기 모두 로그아웃"
bff_login "$browser" "$BASE_URL" "$LOGIN_ID" "$PASSWORD" || fail "화면 로그인"
expect "browser 세션" 200 "$(session_status "$browser")"
expect "DELETE /sessions (다른 기기 모두)" 204 "$(devices "$laptop" DELETE)"
expect "browser 세션 (로그아웃한 기기)" 401 "$(session_status "$browser")"
expect "laptop Bearer (이 기기)" 200 "$(bearer_status "$laptop_token")"
expect "phone Bearer (여전히)" 401 "$(bearer_status "$phone_token")"

echo "PASS: 시나리오 28 (기기 로그아웃 → 그 로그인의 Bearer 토큰·화면 세션 바로 끝남)"
