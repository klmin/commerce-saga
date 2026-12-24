#!/usr/bin/env bash
# 앱 서비스 하나를 롤링으로 바꾸는 함수. deploy.sh 가 source 한다 (테스트: tests/rollout-test.sh)
# 부르는 쪽이 정하는 것: DC(docker compose 명령 배열), log 함수, set -euo pipefail

# ALB 헬스체크가 새 컨테이너에 닿는지 기다리는 시간, 닿은 뒤 ALB 가 healthy 로 보기까지 두는 시간(5초 × 2번보다 길게)
ALB_PROBE_TIMEOUT=${ALB_PROBE_TIMEOUT:-60}
ALB_SETTLE=${ALB_SETTLE:-15}

# 컨테이너 상태: healthcheck 가 있으면 healthy/starting/unhealthy, 없으면 running 등
state() { docker inspect -f '{{if .State.Health}}{{.State.Health.Status}}{{else}}{{.State.Status}}{{end}}' "$1"; }

# 바꿀 컨테이너: 실행 중인 것이 하나이고 설정이 바뀌었으면 그 id, 아니면 빈 값(아직 없으면 deploy.sh 끝의 up 이 만든다)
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

# 새 컨테이너를 지우고 옛 것을 그대로 둔다
roll_back() {
  echo "$1 $3 → 되돌린다" >&2
  docker logs --tail 80 "$2" >&2 || true
  docker rm -f "$2" > /dev/null
}

wait_healthy() {
  local svc=$1 new=$2 st deadline=$((SECONDS + 300))
  while :; do
    st=$(state "$new")
    case "$st" in
      healthy) return 0 ;;
      running) sleep 3; return 0 ;;   # healthcheck 없는 컨테이너
      starting) ;;
      *) roll_back "$svc" "$new" "새 컨테이너가 $st"; return 1 ;;
    esac
    if [ "$SECONDS" -ge "$deadline" ]; then
      roll_back "$svc" "$new" "새 컨테이너가 300초 안에 healthy 가 되지 않음"
      return 1
    fi
    sleep 3
  done
}

# ALB 가 새 컨테이너의 호스트 포트를 보고 있는지 확인한다. 대상 등록·보안 그룹이 빠져 있으면 옛 것을 내리는 순간 모두 끊기기 때문이다.
# readiness 는 ALB 만 부른다(Docker healthcheck 는 /actuator/health). 앱의 요청 지표에 성공한 호출이 생기면 닿은 것이다
wait_alb() {
  local svc=$1 new=$2 port=$3 addr metrics deadline=$((SECONDS + ALB_PROBE_TIMEOUT))
  addr=$(docker port "$new" "$port/tcp" | head -n 1)
  log "$svc 새 컨테이너 호스트 포트 ${addr##*:}, ALB 헬스체크를 기다린다"
  while :; do
    metrics=$(curl -fsS --noproxy '*' --max-time 5 "http://127.0.0.1:${addr##*:}/actuator/prometheus" || true)
    if grep '^http_server_requests_seconds_count{' <<< "$metrics" | grep 'uri="/actuator/health/' | grep 'status="200"' > /dev/null; then
      break
    fi
    if [ "$SECONDS" -ge "$deadline" ]; then
      roll_back "$svc" "$new" "호스트 포트 ${addr##*:} 로 ALB 헬스체크(/actuator/health/readiness)가 오지 않음. 대상 그룹·보안 그룹을 본다(deploy/ec2/README.md)"
      return 1
    fi
    sleep 1
  done
  sleep "$ALB_SETTLE"
}

# rollout 서비스 [ALB 가 붙는 컨테이너 포트]
rollout() {
  local svc=$1 port=${2:-} old new grace=40
  old=$(outdated "$svc")
  [ -n "$old" ] || return 0

  log "$svc 롤링"
  # 옛 컨테이너는 그대로 두고(--no-recreate) 새 설정으로 하나를 더 만든다.
  # 새 컨테이너는 뜨자마자 서비스 이름(DNS)에 들어가지만 포트를 열기 전이라 연결이 거절된다.
  # Gateway(Reactor Netty)는 거절된 주소를 건너 다음 주소(옛 컨테이너)로 붙는다(UpstreamAddressFailoverTest)
  "${DC[@]}" up -d --no-deps --no-recreate --scale "$svc=2" "$svc"
  new=$("${DC[@]}" ps -q "$svc" | grep -v "$old")

  wait_healthy "$svc" "$new" || return 1
  if [ -n "$port" ]; then
    wait_alb "$svc" "$new" "$port" || return 1
    grace=60   # 앱이 요청을 계속 받는 SHUTDOWN_DRAIN_WAIT 15초 + graceful shutdown 최대 30초 (ADR 0046)
  fi

  # Spring graceful shutdown 이 처리 중인 요청을 끝내도록 넉넉히.
  # 안쪽 서비스를 부르는 쪽은 서비스 이름(Docker DNS, TTL 600초)으로 붙으므로 DNS 캐시를 몇 초로 줄여 두었다
  # (Gateway: DnsCacheConfig, JVM: docker-compose.ec2.yml 의 sun.net.inetaddr.ttl)
  docker stop -t "$grace" "$old" > /dev/null
  docker rm "$old" > /dev/null
  # compose 가 아는 개수를 1 로 (남은 것은 새 설정이라 다시 만들지 않는다)
  "${DC[@]}" up -d --no-deps --no-recreate --scale "$svc=1" "$svc"
  log "$svc 완료"
}
