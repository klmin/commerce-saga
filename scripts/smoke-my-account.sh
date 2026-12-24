#!/usr/bin/env bash
# 시나리오 34. 내 계정 (docs/scenarios/34-my-account.md, ADR 0044 5절)
#
# 전제: infra(docker-compose.yml, Mailpit·mock-oidc 포함) + infra/mock-oidc.env 로 띄운 auth-service
# 실행: scripts/smoke-my-account.sh
set -euo pipefail
source "$(dirname "$0")/lib/auth.sh"

PASSWORD=${PASSWORD:-account-pass-1}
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
sign_in() { new_browser; user_token_in "$jar" "$1" "$PASSWORD" >/dev/null; } # loginId

# "Google로 계속하기" → 회사 로그인 화면(사용자·이메일을 넣는다) → 콜백. 콜백이 보낸 화면의 경로와 쿼리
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
  echo "/${next##*/}"
}
# 내 계정 API. 응답 코드를 주고 본문은 $body 에
send() { # method path [json]
  local csrf
  csrf=$(_csrf_of "$jar" "$AUTH_URL")
  curl -s -b "$jar" -c "$jar" -o "$body" -w '%{http_code}' -X "$1" -H 'Content-Type: application/json' \
    -H 'Accept: application/json' -H "X-CSRF-TOKEN: $csrf" -d "${3:-}" "$AUTH_URL$2"
}
profile() { curl -s -b "$jar" -H 'Accept: application/json' -o "$body" -w '%{http_code}' "$AUTH_URL/account/profile"; }
field() { sed -nE "s/.*\"$1\":\"?([^\",}]*).*/\1/p" "$body"; } # name
curl -s "$AUTH_URL/csrf" | grep -q '"google","kakao","naver"' || fail "소셜 로그인이 꺼져 있다. infra/mock-oidc.env 로 auth-service 를 띄운다"

alice="acc_$run"; alice=${alice:0:28}
bob="acb_$run"; bob=${bob:0:28}
signup_user "$alice" "$PASSWORD"
signup_user "$bob" "$PASSWORD"

echo "== 34a. 로그인한 사람만 자기 계정을 보고, 닉네임을 바꾼다"
new_browser
expect "로그인하지 않았다" 401 "$(profile)"
sign_in "$alice"
expect "내 계정" 200 "$(profile)"
expect "아이디" "$alice" "$(field loginId)"
expect "이메일" "$alice@example.com" "$(field email)"
expect "닉네임 변경" 200 "$(send PUT /account/nickname '{"nickname":" 푸른고래 "}')"
expect "다듬은 닉네임" "푸른고래" "$(field nickname)"
expect "띄어 쓴 닉네임" 400 "$(send PUT /account/nickname '{"nickname":"푸른 고래"}')"
expect "운영자로 보이는 닉네임" 400 "$(send PUT /account/nickname '{"nickname":"관_리_자"}')"

echo "== 34b. 연결을 눌러야만 소셜 계정이 붙는다"
kakao=(kakao "k-$run" "k-$run@example.com")
expect "누르지 않고 소셜 로그인" /login "$(social_login "${kakao[@]}")"
expect "카카오 연결 시작" 204 "$(send POST /account/identities/kakao)"
expect "카카오 로그인 뒤 화면" "/my-account?linked=kakao" "$(social_login "${kakao[@]}")"
new_browser
social_login "${kakao[@]}" >/dev/null
expect "카카오로 로그인하면 같은 회원" 200 "$(profile)"
expect "아이디" "$alice" "$(field loginId)"

echo "== 34c. 다른 회원에 붙은 소셜 계정은 옮기지 않는다"
sign_in "$bob"
expect "카카오 연결 시작" 204 "$(send POST /account/identities/kakao)"
expect "카카오 로그인 뒤 화면" "/my-account?error=in-use" "$(social_login "${kakao[@]}")"
profile >/dev/null
expect "여전히 그 회원으로 로그인" "$bob" "$(field loginId)"

echo "== 34d. 해제하면 그 소셜 계정으로는 더 로그인되지 않는다"
sign_in "$alice"
expect "카카오 해제" 204 "$(send DELETE /account/identities/kakao)"
new_browser
expect "카카오 로그인 뒤 화면" /social-signup "$(social_login "${kakao[@]}")"

echo "== 34e. 소셜로만 가입한 회원은 하나뿐인 로그인 수단을 해제할 수 없다"
email="only_$run@example.com"
new_browser
social_login google "g-$run" "$email" >/dev/null
expect "코드 요청" 202 "$(send POST /social/signup/codes "{\"email\":\"$email\"}")"
expect "맞는 코드" 200 "$(send POST /social/signup/email "{\"email\":\"$email\",\"emailCode\":\"$(mail_code "$email")\"}")"
expect "가입" 200 "$(send POST /social/signup '{"nickname":"푸른고래"}')"
expect "구글 해제" 409 "$(send DELETE /account/identities/google)"
expect "네이버 연결 시작" 204 "$(send POST /account/identities/naver)"
expect "네이버 로그인 뒤 화면" "/my-account?linked=naver" "$(social_login naver "n-$run" "$email")"
expect "이제 구글 해제" 204 "$(send DELETE /account/identities/google)"

echo "PASS: 시나리오 34 (내 계정)"
