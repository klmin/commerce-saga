#!/usr/bin/env bash
# 브라우저 없이 BFF 로그인 한 바퀴 (ADR 0017, 설계 문서 4절): 화면 주소 → Gateway 로그인 시작 → SAS 로그인 화면 → 폼 로그인
# → 인가 코드 → Gateway 콜백(세션 GW_SESSION) → 돌아갈 곳 → /api/me. 앞단(edge·Caddy)의 경로 나누기와 공개 주소 설정을 함께 본다.
#
#   BASE_URL=http://localhost:18080 bash scripts/smoke-bff-login.sh          (경로 방식: / 와 /auth/ 가 한 주소)
#   BASE_URL=http://localhost bash scripts/smoke-bff-login.sh                (호스트 방식: SAS 는 리다이렉트를 따라 auth 호스트로)
#
# REDIS_RESTART 에 Redis 를 다시 띄우는 명령을 주면 끝에 다시 띄우고 같은 세션 쿠키로 로그인이 남는지 본다 (AOF, ADR 0036)
#   REDIS_RESTART="docker compose -f infra/docker-compose.yml restart redis" BASE_URL=http://localhost bash scripts/smoke-bff-login.sh
#
# 개발용 시드 사용자(auth-service db/dev-seed). 로컬 개발용 값이다
set -euo pipefail

BASE_URL=${BASE_URL:?BASE_URL 이 필요하다 (화면 주소, 예: http://localhost:18080)}
BASE_URL=${BASE_URL%/}
LOGIN_ID=${LOGIN_ID:-user1}
PASSWORD=${PASSWORD:-local-dev-pass}

work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
jar="$work/cookies"
c() { curl -s -c "$jar" -b "$jar" "$@"; }

fail() { echo "FAIL: $*" >&2; exit 1; }

echo "== 세션 없이 /api/me → 401"
code=$(c -o /dev/null -w '%{http_code}' "$BASE_URL/api/me")
[ "$code" = 401 ] || fail "/api/me → $code (기대 401)"

echo "== 로그인 시작 → SAS 로그인 화면"
signin=$(c -L -o /dev/null -w '%{url_effective}' "$BASE_URL/oauth2/authorization/auto?return_to=%2Forders")
case "$signin" in */signin*) ;; *) fail "로그인 화면으로 가지 않았다: $signin" ;; esac
echo "   $signin"
# 로그인 화면(인증 화면 SPA)이 하듯 CSRF 토큰을 GET csrf 본문으로. 주소는 로그인 화면 기준 상대 경로(경로 방식이면 /auth/csrf)
auth_base="${signin%%/signin*}"
csrf=$(c "$auth_base/csrf" | sed -nE 's/.*"token":"([^"]+)".*/\1/p')
[ -n "$csrf" ] || fail "CSRF 토큰을 받지 못했다 ($auth_base/csrf)"

echo "== 폼 로그인 → 인가 코드 → Gateway 콜백 → 돌아갈 곳"
# 폼 action 은 상대 경로(login): 로그인 화면 주소 기준 (경로 방식이면 /auth/login)
login_url="$auth_base/login"
final=$(c -L -o /dev/null -w '%{url_effective}' \
  --data-urlencode "username=$LOGIN_ID" --data-urlencode "password=$PASSWORD" --data-urlencode "_csrf=$csrf" \
  "$login_url")
[ "$final" = "$BASE_URL/orders" ] || fail "로그인 뒤 $final (기대 $BASE_URL/orders)"
echo "   $final"
grep -q 'GW_SESSION' "$jar" || fail "BFF 세션 쿠키(GW_SESSION)가 없다"

echo "== 세션으로 /api/me"
me=$(c "$BASE_URL/api/me")
# userId 는 UUID 문자열 (ADR 0018). 시드 user1 이면 고정 UUID(scripts/lib/users.sh 의 USER1)
grep -qE '"userId":"[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}"' <<< "$me" || fail "/api/me → $me"
if [ "$LOGIN_ID" = user1 ]; then
  case "$me" in *'"userId":"01900000-0000-7000-8001-000000000001"'*) ;; *) fail "user1 의 userId 가 시드 UUID 가 아니다: $me" ;; esac
fi
echo "   $me"

echo "== 세션으로 API (Gateway 가 토큰을 붙여 서비스로)"
code=$(c -o /dev/null -w '%{http_code}' "$BASE_URL/api/points/me")
[ "$code" = 200 ] || fail "/api/points/me → $code (기대 200)"

echo "== 같은 세션으로 API 여러 개를 동시에 (ADR 0031)"
# refresh token 은 갱신마다 바뀐다. 토큰이 끝나 있으면 Gateway 가 세션마다 갱신을 하나로 묶어야 늦은 요청이 옛 토큰으로
# 거절되지(세션이 끝나지) 않는다. CI compose 는 access token 수명을 45초로 둬(Gateway 는 만료 60초 전부터 갱신) 매 요청이 갱신한다.
# 두 번 돌려 회전된 새 refresh token 으로도 갱신되는지 본다. 쿠키 파일은 읽기만(-b) 한다(세션 id 는 그대로)
for round in 1 2; do
  for i in $(seq 1 8); do
    curl -s -b "$jar" -o /dev/null -w '%{http_code}' "$BASE_URL/api/points/me" > "$work/par-$i" &
  done
  wait
  for i in $(seq 1 8); do
    [ "$(cat "$work/par-$i")" = 200 ] || fail "동시 요청 $round-$i → $(cat "$work/par-$i") (기대 200)"
  done
  code=$(c -o /dev/null -w '%{http_code}' "$BASE_URL/api/me")
  [ "$code" = 200 ] || fail "동시 요청 뒤 /api/me → $code (기대 200, 세션이 끝났다)"
  echo "   $round 회: 8개 모두 200"
done

if [ -n "${REDIS_RESTART:-}" ]; then
  echo "== Redis 를 다시 띄워도 같은 세션으로 /api/me (ADR 0036)"
  bash -c "$REDIS_RESTART"
  # 다시 붙는 동안은 5xx 일 수 있다. 401 이면 세션을 잃은 것(AOF 가 남지 않음)
  for i in $(seq 1 30); do
    code=$(c -o /dev/null -w "%{http_code}" "$BASE_URL/api/me")
    [ "$code" = 200 ] && break
    [ "$code" = 401 ] && fail "Redis 재시작 뒤 /api/me → 401 (세션을 잃었다)"
    sleep 2
  done
  [ "$code" = 200 ] || fail "Redis 재시작 뒤 /api/me → $code (기대 200)"
  code=$(c -o /dev/null -w "%{http_code}" "$BASE_URL/api/points/me")
  [ "$code" = 200 ] || fail "Redis 재시작 뒤 /api/points/me → $code (기대 200)"
  echo "   세션이 남았다"
fi

echo "OK: BFF 로그인"
