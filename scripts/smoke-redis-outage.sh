#!/usr/bin/env bash
# 시나리오 27. Redis(세션 저장소)가 다시 뜨거나 멈춰도 로그인이 끝나지 않는다 (후속 23, ADR 0036)
#
#   (a) Redis 를 다시 띄운 뒤에도 같은 세션 쿠키로 /api/me 200 (AOF + 볼륨)
#   (b) 멈춘 동안 로그인 사용자 /api/me 는 503 + Retry-After(Problem Details), 세션 쿠키는 그대로. 비로그인 검색은 200
#   (c) 되살리면 같은 쿠키로 다시 200 (다시 로그인하지 않는다)
#   (d) 멈춘 동안 로그인 시작·CSRF·폼 로그인은 503(로그인시키지 않는다, fail-closed). 로그인 실패 횟수는 Redis 를 다시 띄워도 남는다
#   (e) Redis 컨테이너를 새로 만들어 IP 가 바뀌어도(이미지 교체 배포) 새 주소로 바로 다시 붙는다. REDIS_RECREATE 를 줄 때만
#
#   COMPOSE="docker compose -f infra/docker-compose.yml -f infra/docker-compose.app.yml"
#   REDIS_STOP="$COMPOSE stop redis" REDIS_START="$COMPOSE start redis" BASE_URL=http://localhost bash scripts/smoke-redis-outage.sh
#
# (d) 는 LOCK_LOGIN_ID(기본 user4) 를 이 IP 에서 잠근다(login-lock 15분 동안. 아이디 전체 잠금 문턱(30)에는 닿지 않는다).
# LOCK_MAX_FAILURES 는 auth-service 의 auth.policy.login-max-failures 와 같아야 한다(기본 5). 개발용 시드 사용자·비밀번호(로컬 개발용 값)
set -euo pipefail
source "$(dirname "$0")/lib/bff.sh"

BASE_URL=${BASE_URL:?BASE_URL 이 필요하다 (화면 주소, 예: http://localhost)}
BASE_URL=${BASE_URL%/}
REDIS_STOP=${REDIS_STOP:?REDIS_STOP 이 필요하다 (Redis 를 멈추는 명령)}
REDIS_START=${REDIS_START:?REDIS_START 가 필요하다 (Redis 를 다시 띄우는 명령)}
REDIS_RECREATE=${REDIS_RECREATE:-}   # Redis 를 다른 IP 로 새로 만드는 명령 (비우면 (e) 를 건너뛴다)
LOGIN_ID=${LOGIN_ID:-user1}
LOCK_LOGIN_ID=${LOCK_LOGIN_ID:-user4}
PASSWORD=${PASSWORD:-local-dev-pass}
LOCK_MAX_FAILURES=${LOCK_MAX_FAILURES:-5}
PROBLEM_TYPE=urn:commerce-saga:problem:session-store-unavailable

work=$(mktemp -d)
redis_down=false
cleanup() {
  # 중간에 실패해도 Redis 를 멈춘 채로 두지 않는다
  if $redis_down; then bash -c "$REDIS_START" >/dev/null 2>&1 || true; fi
  rm -rf "$work"
}
trap cleanup EXIT
jar="$work/cookies"

fail() { echo "FAIL: $*" >&2; exit 1; }
stop_redis() { redis_down=true; bash -c "$REDIS_STOP"; }
start_redis() { bash -c "$REDIS_START"; redis_down=false; }
session_cookie() { awk '$6 == "GW_SESSION" { print $7 }' "$jar"; }

# 상태 코드가 기대값이 될 때까지 기다린다(Redis 연결이 끊기거나 다시 붙는 데 몇 초). 끝내 아니면 마지막 코드로 실패.
# never 가 나오면 바로 실패(예: 401 = 세션을 잃었다)
wait_status() { # 기대 never 설명 curl인자...
  local want=$1 never=$2 what=$3 code
  shift 3
  for _ in $(seq 1 30); do
    code=$(curl -s -o /dev/null -w '%{http_code}' "$@")
    [ "$code" = "$want" ] && return 0
    [ "$code" = "$never" ] && fail "$what → $code"
    sleep 2
  done
  fail "$what → $code (기대 $want)"
}

# 503 응답이 Retry-After·no-store 와 함께 바로 왔는지, 본문이 기대한 형태인지. Redis 명령 타임아웃(2s)이 길어지면
# (기본 60초) 요청마다 몇 분씩 걸려 화면이 멈춘다: 15초 안에 답하지 않으면 실패
expect_503() { # 설명 본문에_있어야_할_것 curl인자...
  local what=$1 body_has=$2 headers="$work/headers" body="$work/body" code
  shift 2
  : > "$body"
  code=$(curl -s -m 15 -D "$headers" -o "$body" -w '%{http_code}' "$@") || true
  [ "$code" != 000 ] || fail "$what: 15초 안에 답하지 않았다 (Redis 명령 타임아웃 확인)"
  [ "$code" = 503 ] || fail "$what → $code (기대 503): $(head -c 300 "$body")"
  grep -qi '^retry-after: 5' "$headers" || fail "$what: Retry-After: 5 가 없다"
  grep -qi '^cache-control: no-store' "$headers" || fail "$what: Cache-Control: no-store 가 없다"
  grep -q "$body_has" "$body" || fail "$what: 본문에 '$body_has' 가 없다: $(head -c 300 "$body")"
}

# 세션을 끝내지 않는다: 바로 앞 응답이 로그인한 세션의 쿠키를 지우거나 바꾸지 않았다.
# (쿠키 없이 온 요청에는 Gateway 가 저장하지 못한 새 세션의 쿠키를 줄 수 있다. 원래 세션이 없어 잃는 것이 없다)
session_untouched() { # 설명
  if grep -qi '^set-cookie: *GW_SESSION=' "$work/headers"; then fail "$1: 세션 쿠키를 건드렸다"; fi
}

# 아이디 + 이 IP 로 한 번 로그인해 보고 마지막 주소를 출력한다
try_login() { # login_id password
  local j="$work/try" signin
  rm -f "$j"
  signin=$(bff_start_login "$j" "$BASE_URL" /orders) || fail "로그인 시작"
  bff_submit_login "$j" "$signin" "$1" "$2"
}

echo "== $LOGIN_ID 로그인"
bff_login "$jar" "$BASE_URL" "$LOGIN_ID" "$PASSWORD" /orders || fail "로그인"
session=$(session_cookie)
signin=$(bff_start_login "$work/probe" "$BASE_URL" /orders) || fail "로그인 시작"
auth_base=${signin%%/signin*}
echo "   로그인 화면 $signin"

echo "== (a) Redis 를 다시 띄워도 같은 세션으로 /api/me"
stop_redis
start_redis
wait_status 200 401 "Redis 재시작 뒤 /api/me (401 이면 세션을 잃었다)" -b "$jar" "$BASE_URL/api/me"
wait_status 200 401 "Redis 재시작 뒤 /api/points/me" -b "$jar" "$BASE_URL/api/points/me"
echo "   세션이 남았다"

echo "== (b) 멈춘 동안: 로그인 사용자는 503, 비로그인 조회는 200"
stop_redis
wait_status 503 401 "Redis 가 멈춘 동안 /api/me (401 이면 세션을 끝냈다)" -b "$jar" "$BASE_URL/api/me"
expect_503 "/api/me" "\"type\":\"$PROBLEM_TYPE\"" -b "$jar" "$BASE_URL/api/me"
grep -qi '^content-type: application/problem+json' "$work/headers" || fail "/api/me: Problem Details 가 아니다"
session_untouched "/api/me"
expect_503 "/api/points/me" "\"type\":\"$PROBLEM_TYPE\"" -b "$jar" "$BASE_URL/api/points/me"
session_untouched "/api/points/me"
[ "$(session_cookie)" = "$session" ] || fail "세션 쿠키가 바뀌었다"
code=$(curl -s -o /dev/null -w '%{http_code}' "$BASE_URL/api/search/products?q=%EB%A7%88%EC%9A%B0")
[ "$code" = 200 ] || fail "비로그인 검색 → $code (기대 200, 세션 저장소와 상관없다)"
echo "   /api/me·/api/points/me 503 + Retry-After, 쿠키 그대로, 비로그인 검색 200"

echo "== (d) 멈춘 동안: 로그인을 시작하지도 통과시키지도 않는다"
# 로그인한 화면에서 다시 로그인을 시작해도(예: 관리자 화면으로) 지금 세션을 바꾸지 않는다
expect_503 "로그인 시작" "잠시 후 다시" -H 'Accept: text/html' -b "$jar" "$BASE_URL/oauth2/authorization/auto?return_to=%2Forders"
session_untouched "로그인 시작"
expect_503 "로그인 시작(쿠키 없음)" "잠시 후 다시" -H 'Accept: text/html' "$BASE_URL/oauth2/authorization/auto?return_to=%2Forders"
expect_503 "CSRF" "\"type\":\"$PROBLEM_TYPE\"" -H 'Accept: application/json' "$auth_base/csrf"
expect_503 "폼 로그인" "잠시 후 다시" -H 'Accept: text/html' \
  --data-urlencode "username=$LOGIN_ID" --data-urlencode "password=$PASSWORD" "$auth_base/login"
echo "   로그인 시작·CSRF·폼 로그인 503"

echo "== (c) 되살리면 같은 쿠키로 /api/me"
start_redis
wait_status 200 401 "Redis 복구 뒤 /api/me (401 이면 세션을 잃었다)" -b "$jar" "$BASE_URL/api/me"
wait_status 200 401 "Redis 복구 뒤 /api/points/me" -b "$jar" "$BASE_URL/api/points/me"
[ "$(session_cookie)" = "$session" ] || fail "세션 쿠키가 바뀌었다"
echo "   다시 로그인하지 않고 200"

echo "== (d) 로그인 실패 횟수는 Redis 를 다시 띄워도 남는다 ($LOCK_LOGIN_ID, 문턱 $LOCK_MAX_FAILURES)"
for i in $(seq 1 $((LOCK_MAX_FAILURES - 1))); do
  final=$(try_login "$LOCK_LOGIN_ID" wrong-password) || fail "로그인 실패 $i"
  case "$final" in */signin\?error) ;; *) fail "틀린 비밀번호 $i 회 → $final (기대 /signin?error)" ;; esac
done
stop_redis
start_redis
wait_status 200 '' "Redis 재시작 뒤 CSRF" "$auth_base/csrf"
final=$(try_login "$LOCK_LOGIN_ID" wrong-password) || fail "로그인 실패 $LOCK_MAX_FAILURES"
case "$final" in */signin\?error) ;; *) fail "틀린 비밀번호 $LOCK_MAX_FAILURES 회 → $final (기대 /signin?error)" ;; esac
# 횟수를 잃었다면 이번 실패가 1회째라 맞는 비밀번호로 로그인된다
final=$(try_login "$LOCK_LOGIN_ID" "$PASSWORD") || fail "잠긴 뒤 로그인"
case "$final" in */signin\?error=locked) ;; *) fail "재시작 전후 합쳐 $LOCK_MAX_FAILURES 번 틀린 뒤 맞는 비밀번호 → $final (기대 잠김)" ;; esac
echo "   재시작 전 $((LOCK_MAX_FAILURES - 1))번 + 뒤 1번 = 잠김"

if [ -n "$REDIS_RECREATE" ]; then
  echo "== (e) Redis 를 다른 IP 로 새로 만들어도 바로 다시 붙는다"
  redis_down=true
  bash -c "$REDIS_RECREATE"
  redis_down=false
  # 옛 주소를 기억하면 Docker DNS TTL(600초) 동안 503 이다. wait_status 는 그보다 먼저 포기한다
  wait_status 200 '' "Redis IP 가 바뀐 뒤 CSRF" "$auth_base/csrf"
  wait_status 200 401 "Redis IP 가 바뀐 뒤 /api/me" -b "$jar" "$BASE_URL/api/me"
  wait_status 200 401 "Redis IP 가 바뀐 뒤 /api/points/me" -b "$jar" "$BASE_URL/api/points/me"
  echo "   세션을 지닌 채 200"
fi

echo "OK: Redis 장애 (시나리오 27)"
