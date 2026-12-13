#!/bin/sh
# Prometheus 기동 (ADR 0013 "경보 문턱값"). 경보 규칙(rules/*.yml)의 ${ALERT_*} 를 문턱값으로 채워 띄운다
#   값 출처(앞이 우선): 이미 있는 환경 변수 ALERT_<이름> → 프로필 파일 alert-profiles/$ALERT_PROFILE.env (기본 demo)
#   demo: 로컬·CI 시나리오에서 바로 보이도록 짧게. prod: 운영 (ADR 0013 표의 "운영이라면")
# 첫 인자가 --check 면 채운 규칙을 promtool 로 검사만 한다 (CI)
set -eu
src=/etc/prometheus
out=/tmp/prometheus-rules
profile=${ALERT_PROFILE:-demo}
profile_file="$src/alert-profiles/$profile.env"

[ -f "$profile_file" ] || { echo "prometheus: 경보 프로필 '$profile' 이 없다 ($profile_file)" >&2; exit 1; }

# 프로필 값은 환경 변수가 없을 때만 쓴다
# 마지막 줄에 줄바꿈이 없어도 읽는다 (k8s ConfigMap 의 |- 는 끝 줄바꿈을 지운다)
while IFS='=' read -r key value || [ -n "$key" ]; do
  case "$key" in ''|\#*) continue ;; esac
  eval "current=\${$key:-}"
  [ -n "$current" ] || export "$key=$value"
done < "$profile_file"

rm -rf "$out" && mkdir -p "$out"
for rule in "$src"/rules/*.yml; do
  script=
  # shellcheck disable=SC2016 # 규칙 파일의 ${ALERT_…} 글자를 찾는다
  for key in $(grep -o '\${ALERT_[A-Z0-9_]*}' "$rule" | sort -u | tr -d '${}'); do
    eval "value=\${$key:-}"
    # 숫자·시간 단위만 받는다 (sed 와 PromQL 에 그대로 들어간다)
    printf '%s' "$value" | grep -Eq '^[0-9]+(\.[0-9]+)?(ms|s|m|h|d)?$' \
      || { echo "prometheus: $key 값이 없거나 숫자·시간이 아니다: '$value'" >&2; exit 1; }
    script="$script s|\${$key}|$value|g;"
  done
  sed "$script" "$rule" > "$out/$(basename "$rule")"
done

if [ "${1:-}" = --check ]; then
  exec /bin/promtool check rules "$out"/*.yml
fi
echo "prometheus: 경보 문턱값 프로필 $profile"
exec /bin/prometheus "$@"
