# 브라우저 없이 BFF 로그인 (ADR 0017, 설계 문서 4절). 스모크 스크립트가 source 해서 쓴다.
#
#   source "$(dirname "$0")/lib/bff.sh"
#   bff_login "$jar" http://localhost user1 local-dev-pass /orders      # 화면 → Gateway → SAS 로그인 폼 → 콜백 → /orders
#
#   signin=$(bff_start_login "$jar" http://localhost /orders)           # 로그인 화면 주소까지만
#   final=$(bff_submit_login "$jar" "$signin" user1 local-dev-pass)     # 폼 제출 뒤 마지막 주소 (실패면 .../signin?error…)
#
# 쿠키는 jar 파일에 쌓인다. 실패는 stderr 에 이유를 쓰고 1 을 돌려준다

# 화면 주소에서 로그인을 시작해 SAS 로그인 화면 주소를 출력한다
bff_start_login() { # jar base_url [return_to]
  local jar=$1 base=${2%/} back=${3:-/orders} signin
  signin=$(curl -s -c "$jar" -b "$jar" -L -o /dev/null -w '%{url_effective}' -G \
    --data-urlencode "return_to=$back" "$base/oauth2/authorization/auto")
  case "$signin" in
    */signin*) echo "$signin" ;;
    *) echo "로그인 화면으로 가지 않았다: $signin" >&2; return 1 ;;
  esac
}

# 로그인 화면(인증 화면 SPA)이 하듯 CSRF 토큰을 GET csrf 본문으로 받아 폼을 제출하고, 리다이렉트를 따라간 마지막 주소를 출력한다.
# csrf·login 은 로그인 화면 기준 상대 경로다(경로 방식이면 /auth/csrf·/auth/login)
bff_submit_login() { # jar signin_url login_id password
  local jar=$1 auth_base=${2%%/signin*} csrf
  csrf=$(curl -s -c "$jar" -b "$jar" "$auth_base/csrf" | sed -nE 's/.*"token":"([^"]+)".*/\1/p')
  [ -n "$csrf" ] || { echo "CSRF 토큰을 받지 못했다 ($auth_base/csrf)" >&2; return 1; }
  curl -s -c "$jar" -b "$jar" -L -o /dev/null -w '%{url_effective}' \
    --data-urlencode "username=$3" --data-urlencode "password=$4" --data-urlencode "_csrf=$csrf" \
    "$auth_base/login"
}

# 로그인 한 바퀴. 돌아갈 곳까지 오고 BFF 세션 쿠키(GW_SESSION)가 생겨야 성공
bff_login() { # jar base_url login_id password [return_to]
  local jar=$1 base=${2%/} back=${5:-/orders} signin final
  signin=$(bff_start_login "$jar" "$base" "$back") || return 1
  final=$(bff_submit_login "$jar" "$signin" "$3" "$4") || return 1
  [ "$final" = "$base$back" ] || { echo "로그인 뒤 $final (기대 $base$back)" >&2; return 1; }
  grep -q 'GW_SESSION' "$jar" || { echo "BFF 세션 쿠키(GW_SESSION)가 없다" >&2; return 1; }
}
