# shellcheck shell=bash
# jq 없이 JSON 에서 값 하나를 꺼낸다 (문자열·숫자·불리언). 없으면 빈 문자열이고 실패로 끝나지 않는다.
#   order_json | field status
#
# 같은 이름이 여러 번 나오면 처음 것이다. 응답은 바깥 필드가 먼저 나오므로 주문의 status 를 읽을 때
# 뒤에 오는 취소 건·환불(cancellations·refunds)의 status 가 잡히지 않는다
field() {
  { grep -oE "\"$1\":\"?[^\",}]*" || true; } | head -1 | sed -E "s/^\"$1\":\"?//"
}
