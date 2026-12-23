#!/usr/bin/env bash
# 시나리오 31. 가입할 때 이메일 인증 (docs/scenarios/31-email-verification.md, ADR 0044)
#
# 전제: infra(docker-compose.yml, Mailpit 포함) + auth-service
# 실행: scripts/smoke-email-verification.sh
set -euo pipefail
source "$(dirname "$0")/lib/auth.sh"

PASSWORD=${PASSWORD:-verify-pass-1}
login_id="mail_$(date +%s)_$$"
login_id=${login_id:0:28}
email="$login_id@example.com"
jar=$(mktemp); headers=$(mktemp)
trap 'rm -f "$jar" "$headers"' EXIT

ok() { echo "  ok  $*"; }
fail() { echo "FAIL: $*" >&2; exit 1; }
expect() { # name expected actual
  [ "$2" = "$3" ] || fail "$1: 기대 '$2', 실제 '$3'"
  ok "$1 → $3"
}
request_code() { # email
  curl -s -b "$jar" -c "$jar" -D "$headers" -o /dev/null -w '%{http_code}' -H 'Content-Type: application/json' \
    -H "X-CSRF-TOKEN: $csrf" -d "{\"email\":\"$1\"}" "$AUTH_URL/account/email-codes"
}
# 가입 폼. 거절이면 돌아간 가입 화면의 error 값, 성공이면 ok
sign_up() { # loginId email code
  local location
  location=$(curl -s -b "$jar" -c "$jar" -o /dev/null -w '%{redirect_url}' --data-urlencode "loginId=$1" \
    --data-urlencode "password=$PASSWORD" --data-urlencode "email=$2" --data-urlencode "emailCode=$3" \
    --data-urlencode "_csrf=$csrf" "$AUTH_URL/signup")
  case "$location" in
    *register\?error=*) echo "${location##*error=}" ;;
    "") echo "no-redirect" ;;
    *) echo ok ;;
  esac
}
wrong_of() { if [ "$1" = 000000 ]; then echo 111111; else echo 000000; fi; }

csrf=$(_csrf_of "$jar" "$AUTH_URL")
[ -n "$csrf" ] || fail "CSRF 토큰을 받지 못했다 ($AUTH_URL)"

echo "== 31a. 코드를 메일로 받는다. 바로 다시 보내지는 못한다"
expect "코드 요청 ($email)" 202 "$(request_code "$email")"
code=$(mail_code "$email")
[[ $code =~ ^[0-9]{6}$ ]] || fail "메일함에 코드가 없다 ($MAILPIT_URL)"
ok "메일함에 6자리 코드 도착"
expect "바로 다시 요청" 429 "$(request_code "$email")"
grep -qi '^retry-after: [0-9]' "$headers" || fail "Retry-After 가 없다"
ok "Retry-After 있음"

echo "== 31b. 틀린 코드·다른 이메일은 거절, 맞는 코드면 가입된다"
expect "틀린 코드" code "$(sign_up "$login_id" "$email" "$(wrong_of "$code")")"
expect "다른 이메일에 같은 코드" code "$(sign_up "$login_id" "other-$email" "$code")"
expect "맞는 코드" ok "$(sign_up "$login_id" "$email" "$code")"
[ -n "$(user_token "$login_id" "$PASSWORD")" ] || fail "가입한 아이디로 로그인하지 못했다"
ok "가입한 아이디로 로그인"

echo "== 31c. 쓴 코드는 다시 쓸 수 없다"
rm -f "$jar"; csrf=$(_csrf_of "$jar" "$AUTH_URL")
expect "같은 코드로 다시 가입" code "$(sign_up "x$login_id" "$email" "$code")"

echo "PASS: 시나리오 31 (가입 이메일 인증)"
