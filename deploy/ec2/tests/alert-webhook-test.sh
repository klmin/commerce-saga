#!/usr/bin/env bash
# 경보 웹훅 (ADR 0013 "경보 전달"): deploy.sh 의 secret.env 만드는 부분을 가짜 aws 로 돌려 본다 (CI infra 워크플로)
#   1. 사이트 설정에 DISCORD_WEBHOOK_PARAM 이 없으면 읽지 않는다. 배포는 그대로 된다
#   2. 있으면 웹훅 주소를 secret.env 에 넣고 compose 가 alertmanager 로만 넘긴다. 로그에는 나오지 않는다
#   3. 파라미터가 없거나 Discord 웹훅 주소가 아니면 컨테이너를 바꾸기 전에 멈춘다. 이때도 값은 나오지 않는다
set -euo pipefail
cd "$(dirname "$0")/../../.."

work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
fail() { echo "FAIL: $*" >&2; exit 1; }
URL=https://discord.com/api/webhooks/123456/token_ci-1

# deploy.sh 에서 함수 둘과 secret.env 를 만드는 괄호 블록만 가져온다
{
  echo 'set -euo pipefail; AWS_REGION=test'
  sed -n '/^site() {/p; /^put_secret() {/,/^}/p; /^($/,/^)$/p' deploy/ec2/deploy.sh
} > "$work/secrets.sh"
grep -q DISCORD_WEBHOOK_URL "$work/secrets.sh" || fail "deploy.sh 에서 시크릿 부분을 찾지 못함"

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

echo "== 1. 설정이 없으면 보내지 않는다"
secrets || fail "설정이 없는데 멈춤: $(cat "$work/log")"
[ ! -s "$work/secret.env" ] || fail "secret.env 가 비어 있지 않음"
jq -e '.services.alertmanager.environment.DISCORD_WEBHOOK_URL == ""' <<< "$(config)" > /dev/null || fail "빈 값이 아님"

echo "== 2. alertmanager 로만 넘긴다"
echo DISCORD_WEBHOOK_PARAM=/commerce-saga/ec2/discord-webhook-url >> "$work/site.env"
secrets "$URL" || fail "멈춤: $(cat "$work/log")"
[ "$(stat -c %a "$work/secret.env")" = 600 ] || fail "secret.env 권한"
got=$(jq -c '[.services | to_entries[] | select(.value | tostring | test("token_ci-1")) | .key]' <<< "$(config)")
[ "$got" = '["alertmanager"]' ] || fail "웹훅을 받는 서비스: $got"

echo "== 3. 없거나 틀리면 멈춘다"
cp "$work/log" "$work/logs"
if secrets ""; then fail "파라미터가 없는데 계속함"; fi
grep -q discord-webhook-url "$work/log" || fail "어느 파라미터인지 알리지 않음"
for bad in "$URL extra" "https://example.com/api/webhooks/123456/token_ci-1" "token_ci-1"; do
  if secrets "$bad"; then fail "틀린 값을 받음"; fi
  cat "$work/log" >> "$work/logs"
done
if grep token_ci "$work/logs"; then fail "값이 로그에 나옴"; fi
echo PASS
