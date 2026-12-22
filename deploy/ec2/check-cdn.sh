#!/usr/bin/env bash
# CloudFront 로 내는 화면 도메인 하나를 확인한다 (ADR 0039·0042). screens_on_s3 를 바꾸고 apply 한 뒤 도메인마다 돌린다.
#
#   deploy/ec2/check-cdn.sh <web|admin|auth> <도메인> [s3|alb] [ALB DNS 이름]
#   예) deploy/ec2/check-cdn.sh web shop.example.com s3 commerce-saga-123.ap-northeast-2.elb.amazonaws.com
#
# - 세 번째 인자: 화면을 어디서 내야 하나(기본 s3). S3 면 index.html no-cache·자산 1년·SPA 경로·없는 자산 404 까지 본다
# - API(web·admin 의 /api/me 401, auth 의 OIDC 설정)는 어느 쪽이든 ALB 로 가야 한다
# - web·admin: 브라우저가 X-Forwarded-Host·Prefix 를 넣어도 로그인 주소(Gateway → auth-service 의 /signin)가 바뀌지 않는지 (ADR 0042 3절)
# - ALB DNS 를 주면 CloudFront 를 거치지 않은 요청이 막히는지 본다(alb_cloudfront_only = true 일 때. 보안 그룹이 연결을 막거나 리스너가 403)
# 환경변수: SCHEME (기본 https, 테스트에서 바꾼다)
set -euo pipefail

[ $# -ge 2 ] || { sed -n '4,5p' "$0" >&2; exit 2; }
screen=$1 domain=$2 expect=${3:-s3} alb=${4:-}
case "$screen" in web|admin|auth) ;; *) echo "모르는 화면: $screen" >&2; exit 2 ;; esac
case "$expect" in s3|alb) ;; *) echo "s3 또는 alb: $expect" >&2; exit 2 ;; esac
base="${SCHEME:-https}://$domain"

work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
fail=0

# 요청 하나: 상태 코드를 내고 헤더·본문은 파일에 남긴다
get() { : > "$work/body"; : > "$work/headers"; curl -sS -o "$work/body" -D "$work/headers" -w '%{http_code}' --max-time 10 "$@" 2>/dev/null || true; }
header() { grep -i "^$1:" "$work/headers" | tail -1 | cut -d: -f2- | tr -d '\r' | sed 's/^ *//'; }
check() { # 설명, 기대(정규식), 실제
  if [[ "$3" =~ $2 ]]; then echo "  ok   $1: $3"; else echo "  FAIL $1: '$3' (기대 $2)"; fail=1; fi
}
# S3 가 낸 응답에만 붙는 헤더(nginx·Caddy 는 내지 않는다)
# 위조한 값(evil)이 들어 있으면 그대로 실패로 보이게
clean() { case "$1" in *evil*) echo "위조 값이 들어감: $1" ;; *) echo "$1" ;; esac; }
origin() { if [ -n "$(header x-amz-request-id)$(header x-amz-version-id)" ] || [ "$(header server)" = AmazonS3 ]; then echo s3; else echo alb; fi; }

echo "$screen ($domain, 화면은 $expect)"

check "/ 상태" '^200$' "$(get "$base/")"
check "/ 원본" "^$expect\$" "$(origin)"
check "/ CloudFront 거침" '.' "$(header x-cache)"
asset=$(grep -o '/assets/[^"]*\.js' "$work/body" | head -1 || true)
if [ "$expect" = s3 ]; then
  check "/ Cache-Control" '^no-cache$' "$(header cache-control)"
  check "화면 경로 /x/y 상태" '^200$' "$(get "$base/cdn-check/route")"
  check "화면 경로 원본" '^s3$' "$(origin)"
  check "화면 경로 index.html" '^yes$' "$(grep -q '<base href="/"' "$work/body" && echo yes || echo no)"
  if [ -n "$asset" ]; then
    check "$asset 상태" '^200$' "$(get "$base$asset")"
    check "$asset Cache-Control" 'immutable' "$(header cache-control)"
  else
    check "index.html 의 자산" '.' ""
  fi
  check "없는 자산 404" '^404$' "$(get "$base/assets/cdn-check-missing.js")"
fi

if [ "$screen" = auth ]; then
  check "OIDC 설정 상태" '^200$' "$(get "$base/.well-known/openid-configuration")"
  check "OIDC 설정 원본" '^alb$' "$(origin)"
  check "OIDC issuer" "^${base//./\\.}\$" "$(grep -o '"issuer" *: *"[^"]*"' "$work/body" | sed 's/.*: *"//; s/"$//')"
else
  check "/api/me 상태(로그인 안 함)" '^401$' "$(get "$base/api/me")"
  check "/api/me 원본" '^alb$' "$(origin)"

  # 로그인 시작 → SAS 인가 → 로그인 화면. 위조한 앞단 헤더가 리다이렉트 주소에 들어가면 CloudFront Function·use-prefix 끄기가 빠진 것
  forged=(-H "X-Forwarded-Host: evil.example" -H "X-Forwarded-Prefix: /evil")
  client=gateway-$([ "$screen" = admin ] && echo admin || echo web)
  check "로그인 시작 상태" '^302$' "$(get "${forged[@]}" "$base/oauth2/authorization/$client")"
  authorize=$(header location)
  check "인가 주소 (위조 헤더 무시)" '^https?://[^/]+/oauth2/authorize\?' "$(clean "$authorize")"
  if [ -n "$authorize" ]; then
    # 실제 EC2 는 303 으로 보낸다(2026-12-22). 302·303 은 같은 "다른 곳으로" 라 둘 다 받고, 위조 여부는 아래 위치로 본다
    check "인가 → 로그인 화면 상태" '^30[23]$' "$(get "${forged[@]}" -H "Accept: text/html" "$authorize")"
    check "로그인 화면 주소 (위조 헤더 무시)" '^(https?://[^/]+)?/signin' "$(clean "$(header location)")"
  fi
fi

if [ -n "$alb" ]; then
  # 잠그면 보안 그룹이 CloudFront 원본 대역만 받아 여기서는 연결이 안 된다(000). CloudFront 대역 안에서 오면 리스너가 403
  code=$(get -k --connect-timeout 5 -H "Host: $domain" "https://$alb/")
  case "$code" in 000) code="000 (보안 그룹이 막음)" ;; 403) code="403 (리스너가 막음)" ;; esac
  check "ALB 직접 요청 막힘" '^(000|403) ' "$code"
fi

if [ "$fail" != 0 ]; then echo "실패"; exit 1; fi
echo "통과"
