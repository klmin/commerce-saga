# shellcheck shell=bash
# 스모크 확인 함수: 준비될 때까지 다시 시도하고, 끝내 실패하면 어느 확인인지와 마지막 값을 출력한다.
# 컨테이너가 healthy 가 된 직후에는 앞단(Caddy·Gateway)이 아직 연결을 못 잡아 한 번만 보면 가끔 실패한다.
#
#   source scripts/lib/smoke-check.sh
#   page_has URL TEXT [curl 옵션...]          본문(2xx)에 TEXT(고정 문자열)가 있다
#   status_is URL CODE [curl 옵션...]         응답 코드
#   redirect_is URL LOCATION [curl 옵션...]   리다이렉트 주소가 정확히 LOCATION
#   redirect_has URL TEXT [curl 옵션...]      리다이렉트 주소에 TEXT 가 있다
#
# 환경: SMOKE_TRIES(기본 15), SMOKE_INTERVAL(초, 기본 2)

_smoke_retry() { # 설명, 판정 함수, 인자...
  local desc=$1 i
  shift
  for ((i = 1; i <= ${SMOKE_TRIES:-15}; i++)); do
    if "$@"; then return 0; fi
    sleep "${SMOKE_INTERVAL:-2}"
  done
  echo "::error::스모크 확인 실패: $desc (마지막 값: ${_smoke_last:-없음})" >&2
  return 1
}

_page_has() {
  local body code
  body=$(curl -s -w '\n%{http_code}' "${@:3}" "$1") || { _smoke_last="연결 실패"; return 1; }
  code=${body##*$'\n'}
  body=${body%$'\n'*}
  [[ $code == 2* ]] && grep -qF -- "$2" <<<"$body" && return 0
  body=${body//$'\n'/ }   # ::error:: 는 한 줄
  _smoke_last="HTTP $code ${body:0:200}"
  return 1
}
_status_is() {
  _smoke_last=$(curl -s -o /dev/null -w '%{http_code}' "${@:3}" "$1")
  [ "$_smoke_last" = "$2" ]
}
_redirect_is() {
  _smoke_last=$(curl -s -o /dev/null -w '%{redirect_url}' "${@:3}" "$1")
  [ "$_smoke_last" = "$2" ]
}
_redirect_has() {
  _smoke_last=$(curl -s -o /dev/null -w '%{redirect_url}' "${@:3}" "$1")
  case $_smoke_last in *"$2"*) return 0 ;; *) return 1 ;; esac
}

page_has() { _smoke_retry "$1 본문에 $2" _page_has "$@"; }
status_is() { _smoke_retry "$1 → $2" _status_is "$@"; }
redirect_is() { _smoke_retry "$1 → 리다이렉트 $2" _redirect_is "$@"; }
redirect_has() { _smoke_retry "$1 → 리다이렉트에 $2" _redirect_has "$@"; }
