#!/usr/bin/env bash
# 시나리오 32. 비밀번호 재설정 (docs/scenarios/32-password-reset.md, ADR 0044 6절)
#
# 전제: infra(docker-compose.yml, Mailpit 포함) + auth-service
# 실행: scripts/smoke-password-reset.sh
set -euo pipefail
source "$(dirname "$0")/lib/auth.sh"

OLD=${OLD_PASSWORD:-reset-old-pass}
NEW=${NEW_PASSWORD:-reset-new-pass}
login_id="reset_$(date +%s)_$$"
login_id=${login_id:0:28}
email="$login_id@example.com"
jar=$(mktemp); device=$(mktemp)
trap 'rm -f "$jar" "$device"' EXIT

ok() { echo "  ok  $*"; }
fail() { echo "FAIL: $*" >&2; exit 1; }
expect() { # name expected actual
  [ "$2" = "$3" ] || fail "$1: 기대 '$2', 실제 '$3'"
  ok "$1 → $3"
}
post_json() { # path json
  curl -s -b "$jar" -c "$jar" -o /dev/null -w '%{http_code}' -H 'Content-Type: application/json' \
    -H "X-CSRF-TOKEN: $csrf" -d "$2" "$AUTH_URL$1"
}
request_code() { post_json /account/password-resets/codes "{\"email\":\"$1\"}"; } # email
reset() { # code password
  post_json /account/password-resets "{\"email\":\"$email\",\"emailCode\":\"$1\",\"newPassword\":\"$2\"}"
}
# 로그인한 브라우저(쿠키)로 기기 목록을 부른다. 끝난 세션이면 401
device_status() { curl -s -b "$device" -o /dev/null -w '%{http_code}' "$AUTH_URL/sessions"; }
can_login() { if user_token "$login_id" "$1" > /dev/null 2>&1; then echo yes; else echo no; fi; } # password
wrong_of() { if [ "$1" = 000000 ]; then echo 111111; else echo 000000; fi; }

signup_user "$login_id" "$OLD"
user_token_in "$device" "$login_id" "$OLD" > /dev/null
csrf=$(_csrf_of "$jar" "$AUTH_URL")
[ -n "$csrf" ] || fail "CSRF 토큰을 받지 못했다 ($AUTH_URL)"

echo "== 32a. 가입한 이메일이든 아니든 답은 같다. 코드는 가입한 메일함에만 간다"
expect "가입한 이메일" 202 "$(request_code "$email")"
code=$(mail_code "$email")
[[ $code =~ ^[0-9]{6}$ ]] || fail "메일함에 코드가 없다 ($MAILPIT_URL)"
ok "메일함에 6자리 코드 도착"
expect "가입되지 않은 이메일" 202 "$(request_code "nobody-$email")"
expect "그 메일함의 코드" "" "$(mail_code "nobody-$email")"

echo "== 32b. 틀린 코드·짧은 비밀번호로는 바뀌지 않는다"
expect "틀린 코드" 400 "$(reset "$(wrong_of "$code")" "$NEW")"
expect "짧은 비밀번호" 400 "$(reset "$code" short)"
expect "로그인해 둔 기기는 그대로" 200 "$(device_status)"

echo "== 32c. 맞는 코드면 바뀌고, 로그인해 둔 기기가 모두 끝난다"
expect "맞는 코드" 204 "$(reset "$code" "$NEW")"
expect "로그인해 둔 기기" 401 "$(device_status)"
expect "옛 비밀번호로 로그인" no "$(can_login "$OLD")"
expect "새 비밀번호로 로그인" yes "$(can_login "$NEW")"
expect "쓴 코드로 다시" 400 "$(reset "$code" "$OLD")"

echo "PASS: 시나리오 32 (비밀번호 재설정)"
