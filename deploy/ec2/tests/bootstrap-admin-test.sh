#!/usr/bin/env bash
# 첫 최고 관리자의 비밀번호 (ADR 0066): deploy.sh 의 secret.env 만드는 부분을 가짜 aws 로 돌려 본다 (CI infra 워크플로)
#   1. 사이트 설정에 BOOTSTRAP_ADMIN_PASSWORD_PARAM 이 없으면 빈 값이다. 아이디는 늘 넘긴다(가입을 막는다)
#   2. 있으면 compose 가 auth-service 로만 넘긴다. 로그에는 나오지 않는다
#   3. 파라미터가 없거나 형식이 다르면 컨테이너를 바꾸기 전에 멈춘다. 이때도 값은 나오지 않는다
set -euo pipefail
cd "$(dirname "$0")/../../.."

work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
fail() { echo "FAIL: $*" >&2; exit 1; }
PASSWORD=ci-only_Pass.1~

# deploy.sh 에서 함수 둘과 secret.env 를 만드는 괄호 블록만 가져온다
{
  echo 'set -euo pipefail; AWS_REGION=test'
  sed -n '/^site() {/p; /^put_secret() {/,/^}/p; /^($/,/^)$/p' deploy/ec2/deploy.sh
} > "$work/secrets.sh"
grep -q AUTH_BOOTSTRAP_ADMIN_PASSWORD "$work/secrets.sh" || fail "deploy.sh 에서 시크릿 부분을 찾지 못함"

mkdir "$work/bin"
cat > "$work/bin/aws" <<'SH'
#!/bin/sh
[ -n "${FAKE_VALUE:-}" ] || { echo ParameterNotFound >&2; exit 254; }
printf '%s\n' "$FAKE_VALUE"
SH
chmod +x "$work/bin/aws"
secrets() { STATE=$work FAKE_VALUE=${1:-} PATH="$work/bin:$PATH" bash "$work/secrets.sh" > "$work/log" 2>&1; }

echo REGISTRY=ghcr.io/example/commerce-saga > "$work/site.env"
for s in auth coupon inventory notification order payment point product search; do echo "${s^^}_SERVICE_TAG=test"; done >> "$work/site.env"
echo GATEWAY_TAG=test >> "$work/site.env"
config() {
  docker compose -f infra/docker-compose.yml -f infra/docker-compose.app.yml -f deploy/ec2/docker-compose.ec2.yml \
    --env-file "$work/site.env" --env-file "$work/secret.env" config --format json
}
auth_env() { jq -r ".services[\"auth-service\"].environment.AUTH_BOOTSTRAP_ADMIN_$1" <<< "$(config)"; }

echo "== 1. 설정이 없으면 만들지 않는다"
secrets || fail "설정이 없는데 멈춤: $(cat "$work/log")"
[ "$(auth_env PASSWORD)" = "" ] || fail "빈 값이 아님"
[ "$(auth_env LOGIN_ID)" = orderly_owner ] || fail "아이디가 다름"

echo "== 2. auth-service 로만 넘긴다"
echo BOOTSTRAP_ADMIN_PASSWORD_PARAM=/commerce-saga/ec2/bootstrap-admin-password >> "$work/site.env"
secrets "$PASSWORD" || fail "멈춤: $(cat "$work/log")"
[ "$(auth_env PASSWORD)" = "$PASSWORD" ] || fail "값이 바뀌어 넘어감"
got=$(jq -c --arg p "$PASSWORD" '[.services | to_entries[] | select(.value | tostring | contains($p)) | .key]' <<< "$(config)")
[ "$got" = '["auth-service"]' ] || fail "비밀번호를 받는 서비스: $got"

echo "== 3. 없거나 틀리면 멈춘다"
cp "$work/log" "$work/logs"
if secrets ""; then fail "파라미터가 없는데 계속함"; fi
grep -q bootstrap-admin-password "$work/log" || fail "어느 파라미터인지 알리지 않음"
for bad in "ci-only" "$PASSWORD extra" "$PASSWORD\$HOME" "$PASSWORD#1"; do
  if secrets "$bad"; then fail "틀린 값을 받음"; fi
  cat "$work/log" >> "$work/logs"
done
if grep ci-only "$work/logs"; then fail "값이 로그에 나옴"; fi
echo PASS
