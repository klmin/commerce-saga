#!/usr/bin/env bash
# Loki·Tempo 의 S3 저장(infra/docker-compose.obs-s3.yml)을 로컬 compose 의 RustFS 로 확인한다 (ADR 0040, CI obs-s3)
#
#   scripts/smoke-obs-s3.sh
#
# - 버킷이 없으면 만들고(obs-bucket-init), 있으면 그대로 쓴다. 버킷 이름은 OBS_BUCKET 으로 바꾼다
# - 로그는 정상 종료하면, trace 는 받고 30초쯤 뒤 버킷의 loki/·tempo/ 아래로 올라간다
# - 로컬 볼륨(WAL)까지 지우고 다시 띄워도 S3 에서 같은 로그·trace 를 찾는다
# - 같은 버킷의 다른 키(화면 파일)는 건드리지 않는다
# 다른 compose 와 겹치지 않게 프로젝트 이름과 포트를 따로 쓴다. 키는 로컬 RustFS 전용 값이다
set -euo pipefail

root=$(cd "$(dirname "$0")/.." && pwd)
work=$(mktemp -d)
project=obs-s3-smoke-$$
bucket=obs-smoke

# 주소·키는 덧붙임 파일의 기본값(로컬 compose 의 RustFS) 그대로, 버킷 이름만 바꾼다
export OBS_BUCKET=$bucket
# 접두사를 주면(예: OBS_PREFIX=eks- → eks-loki/·eks-tempo/) 그 아래로 본다
prefix=${OBS_PREFIX:-}
# 확인용 aws cli (호스트에서 RustFS 를 본다)
export AWS_ACCESS_KEY_ID=rustfs-local AWS_SECRET_ACCESS_KEY=rustfs-local-secret AWS_DEFAULT_REGION=us-east-1

# 포트는 비어 있는 것을 받는다 (로컬 compose 가 떠 있어도 된다)
cat > "$work/ports.yml" <<'EOF'
services:
  rustfs:
    ports: !override ["127.0.0.1::9000"]
  loki:
    ports: !override ["127.0.0.1::3100"]
  tempo:
    ports: !override ["127.0.0.1::3200", "127.0.0.1::4318"]
EOF
compose() {
  docker compose --progress quiet -p "$project" -f "$root/infra/docker-compose.yml" -f "$root/infra/docker-compose.obs-s3.yml" -f "$work/ports.yml" "$@"
}
cleanup() { compose down -v --remove-orphans > /dev/null 2>&1 || true; rm -rf "$work"; }
trap cleanup EXIT

fail=0
check() { # 설명, 기대, 실제
  if [ "$2" = "$3" ]; then echo "  ok  $1"; else echo "  FAIL $1: 기대 '$2', 실제 '$3'"; fail=1; fi
}
addr() { compose port "$1" "$2" | head -1; }
wait_ready() { # 서비스, 포트
  local url
  url="http://$(addr "$1" "$2")/ready"
  for _ in $(seq 60); do curl -sf -o /dev/null "$url" && return 0; sleep 2; done
  echo "  FAIL $1 이 준비되지 않음"; compose logs "$1" | tail -20; exit 1
}
start() {
  compose up -d loki tempo > /dev/null
  wait_ready loki 3100
  wait_ready tempo 3200
}
keys() { aws s3api list-objects-v2 --bucket "$bucket" --query 'Contents[].Key' --output text | tr '\t' '\n'; }

echo "Loki·Tempo 를 S3 저장으로 띄우면 버킷을 만든다"
start
AWS_ENDPOINT_URL="http://$(addr rustfs 9000)"
export AWS_ENDPOINT_URL
check "버킷 $bucket" "true" "$(aws s3api head-bucket --bucket "$bucket" > /dev/null 2>&1 && echo true || echo false)"
check "obs-bucket-init 이 만듦" "true" "$(compose logs obs-bucket-init | grep -q "버킷 $bucket 만듦" && echo true || echo false)"
# 같은 버킷을 쓰는 화면 파일
echo "<html>" | aws s3 cp - "s3://$bucket/web/index.html" > /dev/null

echo "로그·trace 하나씩"
marker="obs-s3-$(date +%s)-$$"
now=$(date +%s%N)
curl -sf -H 'Content-Type: application/json' "http://$(addr loki 3100)/loki/api/v1/push" \
  -d "{\"streams\":[{\"stream\":{\"service_name\":\"obs-s3-smoke\"},\"values\":[[\"$now\",\"$marker\"]]}]}"
trace_id=$(openssl rand -hex 16)
curl -sf -o /dev/null -H 'Content-Type: application/json' "http://$(addr tempo 4318)/v1/traces" -d "{\"resourceSpans\":[{
  \"resource\":{\"attributes\":[{\"key\":\"service.name\",\"value\":{\"stringValue\":\"obs-s3-smoke\"}}]},
  \"scopeSpans\":[{\"spans\":[{\"traceId\":\"$trace_id\",\"spanId\":\"$(openssl rand -hex 8)\",\"name\":\"obs-s3\",\"kind\":1,
  \"startTimeUnixNano\":\"$now\",\"endTimeUnixNano\":\"$((now + 1000000))\"}]}]}]}"

echo "Tempo 는 실행 중에 S3 로 올린다"
found_block=false
for _ in $(seq 45); do
  if keys | grep -q "^${prefix}tempo/single-tenant/.*/meta.json$"; then found_block=true; break; fi
  sleep 2
done
check "${prefix}tempo/ 아래 block" "true" "$found_block"

echo "정상 종료하면 Loki 도 올린다"
compose stop loki tempo > /dev/null
for svc in loki tempo; do
  check "$svc 정상 종료 (강제 종료면 137)" "0" "$(docker inspect -f '{{.State.ExitCode}}' "$(compose ps -aq "$svc")")"
done
check "${prefix}loki/ 아래 chunk" "true" "$(keys | grep -q "^${prefix}loki/fake/" && echo true || echo false)"
check "${prefix}loki/ 아래 인덱스" "true" "$(keys | grep -q "^${prefix}loki/index/index_" && echo true || echo false)"
check "그 밖의 키는 화면 파일뿐" "web/index.html" "$(keys | grep -v -e "^${prefix}loki/" -e "^${prefix}tempo/" | paste -sd, -)"

echo "볼륨(WAL)까지 지우고 다시 띄워도 S3 에서 찾는다"
compose rm -f loki tempo obs-bucket-init > /dev/null
docker volume rm "${project}_loki-data" "${project}_tempo-data" > /dev/null
start
check "있는 버킷은 그대로 씀" "true" "$(compose logs obs-bucket-init | grep -q "버킷 $bucket 있음" && echo true || echo false)"
since=$(( $(date +%s) - 3600 ))
found_log=false
for _ in $(seq 30); do
  if curl -sf -G "http://$(addr loki 3100)/loki/api/v1/query_range" --data-urlencode 'query={service_name="obs-s3-smoke"}' \
      --data-urlencode "start=${since}000000000" | grep -q "$marker"; then found_log=true; break; fi
  sleep 2
done
check "Loki 에서 로그" "true" "$found_log"
found_trace=false
for _ in $(seq 30); do
  if curl -sf -o /dev/null "http://$(addr tempo 3200)/api/traces/$trace_id"; then found_trace=true; break; fi
  sleep 2
done
check "Tempo 에서 trace" "true" "$found_trace"

if [ "$fail" != 0 ]; then echo "실패"; exit 1; fi
echo "통과"
