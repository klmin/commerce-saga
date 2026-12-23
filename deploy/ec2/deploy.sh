#!/usr/bin/env bash
# EC2 배포 (deploy/ec2/README.md). 배포 워크플로(.github/workflows/deploy-ec2.yml)가 SSM Run Command 로 root 로 부른다:
#   cd /opt/commerce-saga && git checkout --force --detach <release 커밋> && bash deploy/ec2/deploy.sh
# release 커밋 = release/eks 브랜치의 커밋. 그 main 커밋의 파일 + 이미지별 태그(deploy/argocd/apps/release-tags.yaml)
#
# 1. 사이트 설정(공개 주소 등)은 Parameter Store, 이미지 태그는 release-tags.yaml 에서 읽어 env 파일로 만든다
#    토스 비밀 키(payment_gateway = toss 일 때, ADR 0043)와 소셜 로그인 client secret(ADR 0044)은 SecureString 파라미터에서 따로
# 2. GHCR 에서 앱 이미지를 받는다 (public 패키지라 로그인 없음). 인프라 이미지는 버전 고정이라 받지 않는다
# 3. 설정이 바뀐 앱 서비스만 바꾼다 (ADR 0042)
#    - 안쪽 서비스: 롤링. 같은 서비스 컨테이너를 하나 더 띄워 healthy 가 되면 옛 것을 내린다.
#      Gateway·서비스는 서비스 이름(DNS)으로 붙으므로 둘 다 받다가 옛 것이 빠지면 새 것만 받는다
#    - Gateway·auth-service: ALB 가 호스트 포트로 붙어 둘을 같이 띄울 수 없다. 멈추고 다시 만든다(약 1분 API·로그인 끊김)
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
  [ "$(site MAIL_SENDER)" = ses ] || { echo "EMAIL_VERIFICATION=true 면 사이트 설정에 MAIL_SENDER=ses 가 있어야 한다" >&2; exit 1; }
else
  [ -z "$social_apps" ] || { echo "소셜 로그인($social_apps)은 EMAIL_VERIFICATION=true 가 있어야 켜진다" >&2; exit 1; }
fi
# 이메일 인증을 꺼도 MAIL_SENDER=ses 면 auth-service 가 SES 클라이언트를 만든다
if [ "$(site MAIL_SENDER)" = ses ] && [ -z "$(site MAIL_SES_REGION)" ]; then
  echo "MAIL_SENDER=ses 면 사이트 설정에 MAIL_SES_REGION 이 있어야 한다" >&2
  exit 1
fi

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
    key=$(aws ssm get-parameter --region "$AWS_REGION" --name "$param" \
      --with-decryption --query Parameter.Value --output text) \
      || { echo "소셜 로그인 시크릿 파라미터 $param 을 읽지 못했다: put-parameter 로 넣었는지 본다 (deploy/ec2/README.md)" >&2; exit 1; }
    # compose 는 env 파일의 $·따옴표·# 을 해석한다. 붙여 넣다 섞인 공백·줄바꿈도 여기서 걸린다. 값은 출력하지 않는다
    [[ "$key" =~ ^[A-Za-z0-9_.~+/=-]+$ ]] \
      || { echo "$param 에 시크릿에 쓰이지 않는 글자(공백·줄바꿈 등)가 있다" >&2; exit 1; }
    echo "AUTH_${provider}_CLIENT_SECRET=$key" >> "$STATE/secret.env"
  done
)
log "결제 PG: $(site PAYMENT_GATEWAY | grep . || echo fake)"
log "이메일 인증: $(site EMAIL_VERIFICATION | grep . || echo false), 소셜 로그인: ${social_apps:-없음}"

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
# ALB 가 호스트 포트로 바로 붙는 서비스 (docker-compose.ec2.yml 의 ports)
EDGE_SERVICES="auth-service gateway"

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

# 컨테이너 상태: healthcheck 가 있으면 healthy/starting/unhealthy, 없으면 running 등
state() { docker inspect -f '{{if .State.Health}}{{.State.Health.Status}}{{else}}{{.State.Status}}{{end}}' "$1"; }

# 바꿀 컨테이너: 실행 중인 것이 하나이고 설정이 바뀌었으면 그 id, 아니면 빈 값(아직 없으면 4 의 up 이 만든다)
outdated() {
  local svc=$1 old want have
  old=$("${DC[@]}" ps -q "$svc")
  [ -n "$old" ] || return 0
  if [ "$(echo "$old" | wc -l)" -ne 1 ]; then
    echo "$svc 컨테이너가 여러 개다(지난 롤링이 중간에 멈춤?). docker compose ps 로 확인하고 정리한 뒤 다시 배포한다" >&2
    return 1
  fi
  want=$("${DC[@]}" config --hash "$svc" | awk '{print $2}')
  have=$(docker inspect -f '{{index .Config.Labels "com.docker.compose.config-hash"}}' "$old")
  [ "$want" = "$have" ] || echo "$old"
}

rollout() {
  local svc=$1 old new st deadline
  old=$(outdated "$svc")
  [ -n "$old" ] || return 0

  log "$svc 롤링"
  # 옛 컨테이너는 그대로 두고(--no-recreate) 새 설정으로 하나를 더 만든다.
  # 새 컨테이너는 뜨자마자 서비스 이름(DNS)에 들어가지만 포트를 열기 전이라 연결이 거절된다.
  # Gateway(Reactor Netty)는 거절된 주소를 건너 다음 주소(옛 컨테이너)로 붙는다(UpstreamAddressFailoverTest)
  "${DC[@]}" up -d --no-deps --no-recreate --scale "$svc=2" "$svc"
  new=$("${DC[@]}" ps -q "$svc" | grep -v "$old")

  deadline=$((SECONDS + 300))
  while :; do
    st=$(state "$new")
    case "$st" in
      healthy) break ;;
      running) sleep 3; break ;;   # healthcheck 없는 컨테이너
      starting) ;;
      *)
        echo "$svc 새 컨테이너가 $st → 되돌린다" >&2
        docker logs --tail 80 "$new" >&2 || true
        docker rm -f "$new" > /dev/null
        return 1
        ;;
    esac
    if [ "$SECONDS" -ge "$deadline" ]; then
      echo "$svc 새 컨테이너가 300초 안에 healthy 가 되지 않음 → 되돌린다" >&2
      docker logs --tail 80 "$new" >&2 || true
      docker rm -f "$new" > /dev/null
      return 1
    fi
    sleep 3
  done

  # Spring graceful shutdown 이 처리 중인 요청을 끝내도록 넉넉히.
  # 부르는 쪽은 서비스 이름(Docker DNS, TTL 600초)으로 붙으므로 DNS 캐시를 몇 초로 줄여 두었다
  # (Gateway: DnsCacheConfig, JVM: docker-compose.ec2.yml 의 sun.net.inetaddr.ttl)
  docker stop -t 40 "$old" > /dev/null
  docker rm "$old" > /dev/null
  # compose 가 아는 개수를 1 로 (남은 것은 새 설정이라 다시 만들지 않는다)
  "${DC[@]}" up -d --no-deps --no-recreate --scale "$svc=1" "$svc"
  log "$svc 완료"
}

# 설정이 바뀌었으면 멈추고 다시 만든다(stop_grace_period 40초 안에 처리 중 요청을 끝낸다). 그동안 ALB 는 502·503 이고
# healthy 가 되면 ALB 헬스체크(5초 × 2번)가 다시 받는다. 없으면 4 의 up 이 만든다
recreate() {
  local svc=$1 old
  old=$(outdated "$svc")
  [ -n "$old" ] || return 0
  log "$svc 다시 만들기 (그동안 ALB 가 이 서비스로 보내지 못한다)"
  "${DC[@]}" up -d --no-deps --wait --wait-timeout 300 "$svc"
  log "$svc 완료"
}

for svc in $APP_SERVICES; do
  case " $EDGE_SERVICES " in
    *" $svc "*) recreate "$svc" ;;
    *) rollout "$svc" ;;
  esac
done

# --- 4. 나머지 맞추기 ---
log "compose up"
"${DC[@]}" up -d --wait --wait-timeout 900

# 42-2 전 배포가 남긴 Caddy·화면 컨테이너를 내린다(EC2 에서는 띄우지 않는다, ADR 0042). 없으면 아무것도 하지 않는다
"${DC[@]}" --profile local-edge rm --stop --force caddy web admin auth

# 일주일 넘게 안 쓴 이미지 정리 (롤백할 최근 이미지는 남는다)
docker image prune -af --filter "until=168h" > /dev/null || true

"${DC[@]}" ps --format 'table {{.Service}}\t{{.Image}}\t{{.Status}}'
log "끝"
