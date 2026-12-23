#!/usr/bin/env bash
# 시나리오 33. 소셜 로그인 (docs/scenarios/33-social-login.md, ADR 0044)
#
# 전제: infra(docker-compose.yml, Mailpit·mock-oidc 포함) + infra/mock-oidc.env 로 띄운 auth-service
# 실행: scripts/smoke-social-login.sh
set -euo pipefail
source "$(dirname "$0")/lib/auth.sh"

PASSWORD=${PASSWORD:-social-pass-1}
run="$(date +%s)_$$"
jar=$(mktemp); body=$(mktemp)
trap 'rm -f "$jar" "$body"' EXIT

ok() { echo "  ok  $*"; }
fail() { echo "FAIL: $*" >&2; exit 1; }
expect() { # name expected actual
  [ "$2" = "$3" ] || fail "$1: 기대 '$2', 실제 '$3'"
  ok "$1 → $3"
}
redirect_of() { curl -s -b "$jar" -c "$jar" -H 'Accept: text/html' -o /dev/null -w '%{redirect_url}' "$@"; }
new_browser() { rm -f "$jar"; }

# "Google로 계속하기" → 회사 로그인 화면(사용자·이메일을 넣는다) → 콜백. 콜백이 보낸 화면의 경로
social_login() { # provider subject email
  local consent callback next claims="{\"email\":\"$3\"}"
  # Naver 는 ID token 이 아니라 사용자 정보 API 의 response 에 담아 준다
  [ "$1" != naver ] || claims="{\"resultcode\":\"00\",\"response\":{\"id\":\"$2\",\"email\":\"$3\"}}"
  consent=$(redirect_of "$AUTH_URL/social/authorization/$1")
  [[ $consent == */"$1"/authorize\?* ]] || { echo "FAIL: 회사 로그인 화면으로 가지 않는다 ('$consent')" >&2; return 1; }
  callback=$(curl -s -o /dev/null -w '%{redirect_url}' --data-urlencode "username=$2" \
    --data-urlencode "claims=$claims" "$consent")
  # 등록된 콜백은 브라우저가 보는 주소(로컬은 화면 개발 서버)다. 화면 없이도 돌게 auth-service 로 바로 보낸다
  next=$(redirect_of "$AUTH_URL/social/callback/${callback#*/social/callback/}")
  next=${next%%\?*}
  echo "/${next##*/}"
}
# 가입 마무리 API. 응답 코드를 주고 본문은 $body 에
post_json() { # path json
  local csrf
  csrf=$(_csrf_of "$jar" "$AUTH_URL")
  curl -s -b "$jar" -c "$jar" -o "$body" -w '%{http_code}' -H 'Content-Type: application/json' \
    -H "X-CSRF-TOKEN: $csrf" -d "$2" "$AUTH_URL$1"
}
field() { sed -nE "s/.*\"$1\":\"?([^\",}]*).*/\1/p" "$body"; } # name
# 로그인한 브라우저인지
session_status() { curl -s -b "$jar" -H 'Accept: application/json' -o /dev/null -w '%{http_code}' "$AUTH_URL/sessions"; }
verify_email() { # email
  local code
  expect "코드 요청 ($1)" 202 "$(post_json /social/signup/codes "{\"email\":\"$1\"}")"
  code=$(mail_code "$1")
  [[ $code =~ ^[0-9]{6}$ ]] || fail "메일함에 코드가 없다 ($MAILPIT_URL)"
  expect "맞는 코드" 200 "$(post_json /social/signup/email "{\"email\":\"$1\",\"emailCode\":\"$code\"}")"
}

curl -s "$AUTH_URL/csrf" | grep -q '"google","kakao","naver"' || fail "소셜 로그인이 꺼져 있다. infra/mock-oidc.env 로 auth-service 를 띄운다"

new_email="social_$run@example.com"
echo "== 33a. 첫 로그인은 이메일 코드와 닉네임으로 가입한다"
expect "구글 로그인 뒤 화면" /social-signup "$(social_login google "new-$run" "$new_email")"
expect "아직 로그인되지 않았다" 401 "$(session_status)"
expect "이메일 인증 전 가입" 409 "$(post_json /social/signup '{"nickname":"푸른 고래"}')"
verify_email "$new_email"
expect "이미 가입된 이메일인가" false "$(field registered)"
expect "가입" 200 "$(post_json /social/signup '{"nickname":"푸른 고래"}')"
expect "로그인됐다" 200 "$(session_status)"

echo "== 33b. 다음부터는 바로 로그인된다. 회사의 이메일이 바뀌어도 같은 회원이다"
new_browser
expect "가입 화면으로 가지 않는다" no "$([ "$(social_login google "new-$run" "changed-$new_email")" = /social-signup ] && echo yes || echo no)"
expect "로그인됐다" 200 "$(session_status)"

echo "== 33c. 이메일이 기존 회원과 같으면 코드를 맞힌 뒤 알리고, 연결하면 그 회원이다"
login_id="soc_$run"; login_id=${login_id:0:28}
signup_user "$login_id" "$PASSWORD"
new_browser
expect "구글 로그인 뒤 화면" /social-signup "$(social_login google "link-$run" "$login_id@example.com")"
verify_email "$login_id@example.com"
expect "이미 가입된 이메일인가" true "$(field registered)"
expect "새로 가입은 거절" 409 "$(post_json /social/signup '{"nickname":"푸른 고래"}')"
expect "연결" 200 "$(post_json /social/signup/link '{}')"
expect "로그인됐다" 200 "$(session_status)"
[ -n "$(user_token "$login_id" "$PASSWORD")" ] || fail "연결한 뒤 비밀번호로 로그인하지 못했다"
ok "비밀번호로도 그대로 로그인된다"

echo "== 33d. 회사 화면에서 취소하면 로그인 화면으로 돌아온다"
new_browser
state=$(_query_param "$(redirect_of "$AUTH_URL/social/authorization/google")" state)
cancelled=$(redirect_of "$AUTH_URL/social/callback/google?error=access_denied&state=$state")
expect "취소 뒤 화면" "signin?error=social" "${cancelled##*/}"

echo "== 33e. 카카오(OIDC)와 네이버(사용자 정보 API)도 같은 흐름이다. 사용자 id 가 같아도 회사가 다르면 다른 사람이다"
for provider in kakao naver; do
  new_browser
  expect "$provider 로그인 뒤 화면" /social-signup "$(social_login "$provider" "new-$run" "${provider}_$run@example.com")"
  verify_email "${provider}_$run@example.com"
  expect "가입" 200 "$(post_json /social/signup '{"nickname":"푸른 고래"}')"
  new_browser
  expect "다시 오면 가입 화면으로 가지 않는다" no "$([ "$(social_login "$provider" "new-$run" "${provider}_$run@example.com")" = /social-signup ] && echo yes || echo no)"
  expect "로그인됐다" 200 "$(session_status)"
done

echo "PASS: 시나리오 33 (소셜 로그인)"
