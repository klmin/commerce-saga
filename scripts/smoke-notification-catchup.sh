#!/usr/bin/env bash
# 시나리오 8. 알림 서비스 장애 격리 (docs/scenarios/08-notification-down.md)
#
# smoke-saga.sh 를 notification-service 없이 먼저 돌린 뒤(주문은 정상 완료·취소),
# notification-service 를 띄우고 이 스크립트를 실행한다.
# 내려가 있던 동안 쌓인 order.events 를 이어서 처리해 알림이 만들어지는지 확인한다.
set -euo pipefail
# access token (ADR 0008). 개발용 시드 사용자 USER1~USER4, 관리자 ADMIN (고정 UUID, lib/users.sh)
source "$(dirname "$0")/lib/auth.sh"

NOTIFICATION_URL=${NOTIFICATION_URL:-http://localhost:8085}
TIMEOUT_SECONDS=${TIMEOUT_SECONDS:-30}

count_type() { # userId type
  curl -sf "$NOTIFICATION_URL/notifications/me?size=50" -H "$(auth "$1")" | grep -o "\"type\":\"$2\"" | wc -l | tr -d ' '
}

wait_for() { # userId type
  local deadline=$(( $(date +%s) + TIMEOUT_SECONDS ))
  while [ "$(date +%s)" -le "$deadline" ]; do
    if [ "$(count_type "$1" "$2")" -ge 1 ]; then
      echo "  ok  $(user_label "$1") 알림 $2 $(count_type "$1" "$2")건"
      return 0
    fi
    sleep 0.5
  done
  echo "FAIL: $(user_label "$1") 알림 $2 없음" >&2
  return 1
}

wait_for_either() { # userA userB type: 둘 중 누구든 알림이 생기면 통과 (경쟁에서 누가 질지 모름)
  local deadline=$(( $(date +%s) + TIMEOUT_SECONDS ))
  while [ "$(date +%s)" -le "$deadline" ]; do
    for u in "$1" "$2"; do
      if [ "$(count_type "$u" "$3")" -ge 1 ]; then
        echo "  ok  $(user_label "$u") 알림 $3 $(count_type "$u" "$3")건"
        return 0
      fi
    done
    sleep 0.5
  done
  echo "FAIL: $(user_label "$1")·$(user_label "$2") 알림 $3 없음" >&2
  return 1
}

echo "== 8. 알림 서비스가 내려가 있던 동안의 주문 결과를 다시 뜬 뒤 알림으로 남김"
wait_for "$USER1" OrderCompleted   # smoke-saga 1번 (정상 주문)
# smoke-saga 2번(품절)은 주문 전 재고 확인에서 409 라 주문이 없다 (ADR 0025). 재고 예약 실패 취소는 2b 의 진 쪽
wait_for_either "$USER3" "$USER4" OrderCancelled   # smoke-saga 2b번 (마지막 1개 경쟁에서 진 주문)
wait_for "$USER2" OrderCancelled   # smoke-saga 3번 (결제 실패 보상)
echo "PASS"
