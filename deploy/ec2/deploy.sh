#!/usr/bin/env bash
# EC2 배포 (deploy/ec2/README.md). 배포 워크플로(.github/workflows/deploy-ec2.yml)가 SSM Run Command 로 root 로 부른다:
#   cd /opt/commerce-saga && git checkout --force --detach <release 커밋> && bash deploy/ec2/deploy.sh
# release 커밋 = release/eks 브랜치의 커밋. 그 main 커밋의 파일 + 이미지별 태그(deploy/argocd/apps/release-tags.yaml)
#
# 1. 사이트 설정(공개 주소 등)은 Parameter Store, 이미지 태그는 release-tags.yaml 에서 읽어 env 파일로 만든다
#    토스 비밀 키(payment_gateway = toss 일 때, ADR 0043), 소셜 로그인 client secret(ADR 0044), 첫 최고 관리자 비밀번호(ADR 0066), 경보 웹훅(ADR 0013)은 SecureString 파라미터에서 따로
# 2. GHCR 에서 앱 이미지를 받는다 (public 패키지라 로그인 없음). 인프라 이미지는 버전 고정이라 받지 않는다
# 3. 새 토픽과 outbox 커넥터를 준비하고(outbox-relay.sh), 설정이 바뀐 앱 서비스만 롤링한다 (rollout.sh): 하나 더 띄워 healthy 가 되면 옛 것을 내린다
#    - 안쪽 서비스: Gateway·서비스가 서비스 이름(DNS)으로 붙으므로 둘 다 받다가 옛 것이 빠지면 새 것만 받는다
#    - Gateway·auth-service: ALB 에 미리 등록해 둔 호스트 포트 둘을 번갈아 쓴다 (ADR 0046)
# 4. 나머지(처음 배포, 인프라·관측성 설정 변경)는 compose up 으로 맞춘다. 인프라 재생성은 무중단이 아니다
set -euo pipefail

ROOT=$(cd "$(dirname "$0")/../.." && pwd)
cd "$ROOT"

STATE=/var/lib/commerce-saga
mkdir -p "$STATE"
# AWS_REGION, SITE_ENV_PARAM (user-data 가 만든다)
# shellcheck disable=SC1091
source /etc/commerce-saga/bootstrap.env

log() { echo "[$(date +%H:%M:%S)] $*"; }

# --- 1. env 파일 ---
aws ssm get-parameter --region "$AWS_REGION" --name "$SITE_ENV_PARAM" --query Parameter.Value --output text > "$STATE/site.env"

TAGS_FILE=deploy/argocd/apps/release-tags.yaml
[ -f "$TAGS_FILE" ] || { echo "$TAGS_FILE 이 없다: release/eks 의 release 커밋으로 checkout 해야 한다" >&2; exit 1; }
# auth-service: <커밋> → AUTH_SERVICE_TAG=<커밋>
sed -n 's/^      \([a-z0-9-]*\): *\([0-9a-f]*\)$/\1 \2/p' "$TAGS_FILE" \
  | awk '{ n = toupper($1); gsub("-", "_", n); print n "_TAG=" $2 }' > "$STATE/release.env"

log "배포: $(git rev-parse --short HEAD) $(git log -1 --format=%s)"
cat "$STATE/release.env"

# 사이트 설정의 값 하나 (없으면 빈 값)
site() { sed -n "s/^$1=//p" "$STATE/site.env" | tail -1; }

# 이메일 인증·소셜 로그인 (ADR 0044). 사이트 설정을 손으로 고칠 수 있어 컨테이너를 바꾸기 전에 짝이 맞는지 본다.
# 일부만 넣으면 코드 메일이 가지 않아 가입이 막히거나, auth-service 가 뜨지 않아 로그인이 끊긴다
social_apps=$(sed -n 's/^AUTH_\([A-Z]*\)_CLIENT_ID=..*/\1/p' "$STATE/site.env" | xargs)
if [ "$(site EMAIL_VERIFICATION)" = true ]; then
  case "$(site MAIL_SENDER)" in
    ses) ;;
    smtp)
      for key in MAIL_SMTP_HOST MAIL_SMTP_USERNAME MAIL_SMTP_PASSWORD_PARAM; do
        [ -n "$(site "$key")" ] || { echo "MAIL_SENDER=smtp 면 사이트 설정에 $key 가 있어야 한다" >&2; exit 1; }
      done
      ;;
    *) echo "EMAIL_VERIFICATION=true 면 사이트 설정에 MAIL_SENDER=smtp 나 ses 가 있어야 한다" >&2; exit 1 ;;
  esac
else
  [ -z "$social_apps" ] || { echo "소셜 로그인($social_apps)은 EMAIL_VERIFICATION=true 가 있어야 켜진다" >&2; exit 1; }
fi
# 이메일 인증을 꺼도 MAIL_SENDER=ses 면 auth-service 가 SES 클라이언트를 만든다
if [ "$(site MAIL_SENDER)" = ses ] && [ -z "$(site MAIL_SES_REGION)" ]; then
  echo "MAIL_SENDER=ses 면 사이트 설정에 MAIL_SES_REGION 이 있어야 한다" >&2
  exit 1
fi

# SecureString 파라미터의 값을 secret.env 에 <이름>=<값> 으로 더한다: put_secret <이름> <파라미터> [값의 정규식]. 값은 출력하지 않는다.
# compose 는 env 파일의 $·따옴표·# 을 해석한다. 붙여 넣다 섞인 공백·줄바꿈도 여기서 걸린다
put_secret() {
  local value pattern=${3:-^[A-Za-z0-9_.~+/=-]+$}
  value=$(aws ssm get-parameter --region "$AWS_REGION" --name "$2" \
    --with-decryption --query Parameter.Value --output text) \
    || { echo "시크릿 파라미터 $2 을 읽지 못했다: put-parameter 로 넣었는지, 인스턴스 역할에 권한이 있는지 본다 (deploy/ec2/README.md)" >&2; exit 1; }
  [[ "$value" =~ $pattern ]] \
    || { echo "$2 의 값이 $1 의 형식이 아니다(공백·줄바꿈이 섞였거나 다른 값을 넣었는지 본다)" >&2; exit 1; }
  echo "$1=$value" >> "$STATE/secret.env"
}

# 토스 비밀 키 (ADR 0043). 사이트 설정에는 SecureString 파라미터 이름만 있다. 복호화한 값은 root 만 읽는 파일에 두고
# compose 가 payment-service 환경 변수로만 넘긴다. 가짜 PG 면 빈 파일
(
  umask 077
  : > "$STATE/secret.env"
  if [ "$(site PAYMENT_GATEWAY)" = toss ]; then
    # 클라이언트 키는 공개 값이라 틀리면 그대로 보여 준다(복사할 때 붙은 끝의 "." 같은 것을 바로 찾게).
    # 단, 이 자리에 비밀 키를 넣는 실수가 있어(2026-12-22) 클라이언트 키 모양일 때만. 배포 로그는 공개된다
    # 형식이 틀리면 배포는 되지만 결제창이 "인증되지 않은 클라이언트 키"로 뜨지 않는다(2026-12-22) → 여기서 멈춘다.
    # 테스트 키 두 종류: 결제위젯 연동 키 test_gck_/test_gsk_, API 개별 연동 키 test_ck_/test_sk_(결제창, 사업자 없이 받음).
    # 화면은 클라이언트 키 접두사로 위젯·결제창을 고르고, 비밀 키는 같은 종류여야 한다(섞으면 토스가 INVALID_API_KEY)
    client=$(site TOSS_CLIENT_KEY)
    shown="'$client'"
    [[ "$client" =~ ^(test|live)_g?ck_ && "$client" != *sk_* ]] || shown="(클라이언트 키 모양이 아니라 값은 숨김. 비밀 키를 넣지 않았는지 본다)"
    [[ "$client" =~ ^test_(g?)ck_[A-Za-z0-9_]+$ ]] \
      || { echo "TOSS_CLIENT_KEY 가 토스 테스트 클라이언트 키(test_gck_… 또는 test_ck_…)가 아니다: $shown" >&2; exit 1; }
    kind=${BASH_REMATCH[1]}
    param=$(site TOSS_SECRET_KEY_PARAM)
    [ -n "$param" ] || { echo "site.env 에 TOSS_SECRET_KEY_PARAM 이 없다" >&2; exit 1; }
    key=$(aws ssm get-parameter --region "$AWS_REGION" --name "$param" \
      --with-decryption --query Parameter.Value --output text) \
      || { echo "토스 비밀 키 파라미터 $param 을 읽지 못했다: put-parameter 로 넣었는지 본다 (deploy/ec2/README.md)" >&2; exit 1; }
    # 테스트 키만 (ADR 0043: 실결제 없음). 값은 출력하지 않는다
    [[ "$key" =~ ^test_${kind}sk_[A-Za-z0-9_]+$ ]] \
      || { echo "$param 이 클라이언트 키(test_${kind}ck_…)와 짝인 토스 테스트 비밀 키(test_${kind}sk_…)가 아니다" >&2; exit 1; }
    echo "TOSS_SECRET_KEY=$key" >> "$STATE/secret.env"
  fi
  # 소셜 로그인 client secret (ADR 0044). client-id 가 있는 회사만, auth-service 로만 넘긴다
  for provider in GOOGLE KAKAO NAVER; do
    [ -n "$(site "AUTH_${provider}_CLIENT_ID")" ] || continue
    param=$(site "AUTH_${provider}_CLIENT_SECRET_PARAM")
    [ -n "$param" ] || { echo "site.env 에 AUTH_${provider}_CLIENT_SECRET_PARAM 이 없다" >&2; exit 1; }
    put_secret "AUTH_${provider}_CLIENT_SECRET" "$param"
  done
  # 메일 서비스의 SMTP 비밀번호(Resend 는 API 키). auth-service 로만 넘긴다
  if [ "$(site EMAIL_VERIFICATION)/$(site MAIL_SENDER)" = true/smtp ]; then
    put_secret MAIL_SMTP_PASSWORD "$(site MAIL_SMTP_PASSWORD_PARAM)"
  fi
  # 첫 최고 관리자의 비밀번호 (ADR 0066). auth-service 로만 넘긴다. 길이는 가입 규칙과 같다
  if [ -n "$(site BOOTSTRAP_ADMIN_PASSWORD_PARAM)" ]; then
    put_secret AUTH_BOOTSTRAP_ADMIN_PASSWORD "$(site BOOTSTRAP_ADMIN_PASSWORD_PARAM)" '^[A-Za-z0-9_.~+/=-]{8,64}$'
  fi
  # 경보를 보낼 Discord 웹훅 (ADR 0013 "경보 전달"). 주소를 알면 누구나 채널에 쓸 수 있어 비밀값이다. alertmanager 로만 넘긴다
  if [ -n "$(site DISCORD_WEBHOOK_PARAM)" ]; then
    put_secret DISCORD_WEBHOOK_URL "$(site DISCORD_WEBHOOK_PARAM)" '^https://(ptb\.|canary\.)?discord(app)?\.com/api/webhooks/[0-9]+/[A-Za-z0-9_-]+$'
  fi
)
log "결제 PG: $(site PAYMENT_GATEWAY | grep . || echo fake)"
log "이메일 인증: $(site EMAIL_VERIFICATION | grep . || echo false), 메일: $(site MAIL_SENDER | grep . || echo 없음), 소셜 로그인: ${social_apps:-없음}"
log "첫 최고 관리자: $([ -n "$(site BOOTSTRAP_ADMIN_PASSWORD_PARAM)" ] && echo "orderly_owner (이미 있으면 그대로)" || echo "만들지 않음 (사이트 설정에 BOOTSTRAP_ADMIN_PASSWORD_PARAM 없음)")"
log "경보 보내기: $([ -n "$(site DISCORD_WEBHOOK_PARAM)" ] && echo Discord || echo "안 함 (사이트 설정에 DISCORD_WEBHOOK_PARAM 없음)")"

COMPOSE_FILES=(-f infra/docker-compose.yml -f infra/docker-compose.app.yml -f deploy/ec2/docker-compose.ec2.yml)
# 관측 버킷이 있으면 Loki·Tempo 를 S3 에 (ADR 0040). 없으면 서버 디스크
if [ -n "$(site OBS_BUCKET)" ]; then
  COMPOSE_FILES+=(-f infra/docker-compose.obs-s3.yml -f deploy/ec2/docker-compose.ec2-obs-s3.yml)
  log "Loki·Tempo 저장: S3 $(site OBS_BUCKET) (loki/·tempo/)"
else
  log "Loki·Tempo 저장: 서버 디스크 (사이트 설정에 OBS_BUCKET 없음)"
fi
DC=(docker compose "${COMPOSE_FILES[@]}" --env-file "$STATE/site.env" --env-file "$STATE/release.env" --env-file "$STATE/secret.env")

# 백엔드 → Gateway 순 (Gateway 가 새 API 를 부르기 전에 서비스가 먼저 바뀌게). 화면은 S3 (deploy-ec2.yml 이 올린다)
APP_SERVICES="auth-service product-service search-service coupon-service order-service inventory-service point-service payment-service notification-service gateway"

# --- 2. 이미지 ---
# 앱 이미지만 받는다. 인프라(Postgres·Kafka·Redis 등)는 compose 파일에 정확한 버전으로 고정해 두고, 그 버전이 바뀌었을 때만
# 4 의 compose up 이 없는 이미지를 받아 다시 만든다. 여기서 인프라까지 pull 하면 같은 태그가 새 이미지로 다시 올라왔을 때
# (베이스 이미지 보안 패치 등) 설정이 그대로여도 compose up 이 그 컨테이너를 다시 만들어 DB 가 잠깐 끊긴다
log "이미지 받기"
# shellcheck disable=SC2086
"${DC[@]}" pull --quiet $APP_SERVICES
"${DC[@]}" build --quiet connect

# --- 3. 앱 바꾸기 ---

# 키 볼륨 권한을 먼저 맞춘다. 롤링은 --no-deps 라 keys-init 을 부르지 않는데, 키 볼륨이 새로 생기면(예: gateway-client-key)
# root 소유라 앱(uid 10001)이 키를 못 만들어 새 컨테이너가 뜨지 않는다. 4 의 compose up 은 롤링이 실패하면 거기까지 가지 못한다.
# chown 만 하므로 여러 번 돌려도 같다
log "키 볼륨 준비"
"${DC[@]}" run --rm -T --no-deps keys-init

# 새 토픽을 앱보다 먼저 만든다 (ADR 0054). 자동 생성을 꺼 두어서, 새 앱이 없는 토픽으로 outbox 를 쓰면 그 DB 의 relay 가 막혀
# 다른 메시지(주문 Saga 커맨드)까지 4 의 compose up 때까지 멈춘다. 있는 토픽은 건너뛴다. 처음 배포라 Kafka 가 아직 없으면 4 가 만든다
if [ -n "$("${DC[@]}" ps -q --status running kafka)" ]; then
  log "토픽 준비"
  "${DC[@]}" run --rm -T --no-deps kafka-init
fi

# shellcheck source=deploy/ec2/outbox-relay.sh
source deploy/ec2/outbox-relay.sh
register_outbox_connectors

# shellcheck source=deploy/ec2/rollout.sh
source deploy/ec2/rollout.sh

for svc in $APP_SERVICES; do
  case "$svc" in
    # ALB 가 호스트 포트로 바로 붙는 둘 (docker-compose.ec2.yml 의 ports). 뒤의 값은 컨테이너 포트
    auth-service) rollout "$svc" 8086 ;;
    gateway) rollout "$svc" 8000 ;;
    *) rollout "$svc" ;;
  esac
done

# --- 4. 나머지 맞추기 ---
log "compose up"
"${DC[@]}" up -d --wait --wait-timeout 900
"${DC[@]}" logs --no-log-prefix outbox-leftover-init

# 42-2 전 배포가 남긴 Caddy·화면 컨테이너를 내린다(EC2 에서는 띄우지 않는다, ADR 0042). 없으면 아무것도 하지 않는다
"${DC[@]}" --profile local-edge rm --stop --force caddy web admin auth

# 일주일 넘게 안 쓴 이미지 정리 (롤백할 최근 이미지는 남는다)
docker image prune -af --filter "until=168h" > /dev/null || true

"${DC[@]}" ps --format 'table {{.Service}}\t{{.Image}}\t{{.Status}}'
free -m
log "끝"
