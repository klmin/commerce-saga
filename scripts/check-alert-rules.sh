#!/usr/bin/env bash
# 경보 규칙을 문턱값 프로필마다 채워 promtool 로 검사한다 (ADR 0013 "경보 문턱값")
#   - 프로필(infra/prometheus/alert-profiles/*.env)마다 빈 자리 없이 채워지고 규칙 문법이 맞는지
#   - demo 프로필이 바꾸기 전 값(로컬·CI 시나리오가 기대하는 문턱값)인지, prod 가 운영 값인지
#   - KafkaDown 이 브로커·exporter 중단에만, ConnectorStalled 가 멈춘 커넥터에만 울리는지 (infra/prometheus/tests, promtool test rules)
#   - 값 하나만 환경 변수로 바꿀 수 있고(compose 가 실제로 넘기는지까지), 숫자·시간이 아닌 값과 없는 프로필은 기동하지 않는지
# 쓰는 법: scripts/check-alert-rules.sh   (Docker 필요. Prometheus 이미지는 infra/docker-compose.yml 의 것)
set -euo pipefail
cd "$(dirname "$0")/.."

image=$(docker compose -f infra/docker-compose.yml config --format json | jq -r .services.prometheus.image)
# entrypoint 로 채운 규칙을 출력한다. 인자: docker run 의 -e 옵션들
render() {
  docker run --rm "$@" -v "$PWD/infra/prometheus:/etc/prometheus:ro" --entrypoint /bin/sh "$image" \
    -c 'sh /etc/prometheus/entrypoint.sh --check >&2 && cat /tmp/prometheus-rules/*.yml'
}
# 경보 하나의 expr·for 줄 (alert 줄부터 다음 alert 줄 전까지)
rule() { awk -v a="- alert: $2" '$0 ~ a {on=1; next} /- alert:/ {on=0} on && /(expr|for):/' <<< "$1"; }
expect() { # 규칙들 경보 기대하는-글자
  # 값 뒤가 줄 끝이나 공백이어야 한다 (60 이 600 에 걸리지 않게)
  local pattern=${3//\*/\\*}
  rule "$1" "$2" | grep -qE -- "${pattern//./\\.}( |$)" || { echo "FAIL $2: '$3' 가 없다" >&2; rule "$1" "$2" >&2; exit 1; }
}

for p in infra/prometheus/alert-profiles/*.env; do
  name=$(basename "$p" .env)
  echo "== 프로필 $name"
  render -e "ALERT_PROFILE=$name" > /dev/null
done

demo=$(render)
expect "$demo" ServiceDown "for: 30s"
expect "$demo" SagaStuck "> 60"
expect "$demo" SagaCompensationStuck "> 120"
expect "$demo" PaymentResultUnknown "> 30"
expect "$demo" PaymentRefundPending "> 60"
expect "$demo" PaymentRefundFailed "commerce_payment_refund_failed) > 0"
expect "$demo" KafkaDown "for: 30s"
expect "$demo" ConsumerLagHigh "> 20"
expect "$demo" ConsumerLagHigh "for: 30s"
expect "$demo" OutboxBacklog "> 30"
expect "$demo" ConnectorStalled "for: 30s"
expect "$demo" ReplicationSlotLag "> 100 * 1024 * 1024"
expect "$demo" CollectorPeerMissing "< 1"
echo "  ok  기본(demo)은 로컬·CI 시나리오의 문턱값"

prod=$(render -e ALERT_PROFILE=prod)
expect "$prod" ServiceDown "for: 2m"
expect "$prod" SagaStuck "> 180"
expect "$prod" PaymentResultUnknown "> 300"
expect "$prod" PaymentRefundPending "> 600"
expect "$prod" ConnectorStalled "for: 2m"
echo "  ok  prod 는 운영 문턱값"

docker run --rm -v "$PWD/infra/prometheus:/etc/prometheus:ro" --entrypoint /bin/sh "$image" \
  -c 'sh /etc/prometheus/entrypoint.sh --check > /dev/null && promtool test rules /etc/prometheus/tests/*.yml'
echo "  ok  KafkaDown 은 브로커·exporter 중단에 울리고 정상·수집기 중단에는 울리지 않는다. ConnectorStalled 는 멈춘 커넥터에만 울린다"

lag=$(render -e ALERT_PROFILE=prod -e ALERT_CONSUMER_LAG=5000 -e ALERT_COLLECTOR_PEERS=2)
expect "$lag" ConsumerLagHigh "> 5000"
expect "$lag" CollectorPeerMissing "< 2"
expect "$lag" SagaStuck "> 180"
echo "  ok  값 하나만 환경 변수로 바꾼다"

# compose 가 프로필의 이름을 모두 컨테이너로 넘기는지, 셸에서 준 값이 실제로 가는지 (docker run -e 가 아니라 compose 경로)
names=$(sed -n 's/^\(ALERT_[A-Z0-9_]*\)=.*/\1/p' infra/prometheus/alert-profiles/*.env | sort -u)
passed=$(ALERT_CONSUMER_LAG=5000 docker compose -f infra/docker-compose.yml config --format json prometheus | jq -c .services.prometheus.environment)
for n in $names; do
  jq -e --arg n "$n" 'has($n)' <<< "$passed" > /dev/null || { echo "FAIL compose 가 $n 을 넘기지 않는다" >&2; exit 1; }
done
jq -e '.ALERT_CONSUMER_LAG == "5000" and .ALERT_SAGA_STUCK_SECONDS == ""' <<< "$passed" > /dev/null \
  || { echo "FAIL compose 가 셸의 값을 넘기지 않는다: $passed" >&2; exit 1; }
# 빈 값은 없는 것으로 본다 (compose 가 넘긴 빈 이름들 + 값 하나)
empty=$(for n in $names; do printf -- '-e %s= ' "$n"; done)
# shellcheck disable=SC2086 # -e 옵션들로 나눈다
lag=$(render $empty -e ALERT_CONSUMER_LAG=5000)
expect "$lag" ConsumerLagHigh "> 5000"
expect "$lag" SagaStuck "> 60"
echo "  ok  compose 가 프로필의 이름을 모두 넘기고, 빈 값은 프로필 값"

if render -e 'ALERT_SAGA_STUCK_SECONDS=1 or vector(1)' > /dev/null 2>&1; then echo "FAIL 숫자가 아닌 값을 받았다" >&2; exit 1; fi
if render -e ALERT_PROFILE=staging > /dev/null 2>&1; then echo "FAIL 없는 프로필로 떴다" >&2; exit 1; fi
echo "  ok  숫자·시간이 아닌 값, 없는 프로필은 거절"
