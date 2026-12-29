# scripts/eks-up.sh · eks-down.sh 가 함께 쓴다 (deploy/eks/README.md). Windows Git Bash 에서도 돈다
# shellcheck shell=bash

ACCOUNT=${1:-}
export AWS_REGION=ap-northeast-2 AWS_DEFAULT_REGION=ap-northeast-2
CLUSTER=orderly
# shellcheck disable=SC2034  # 부르는 쪽에서 쓴다
ALB=orderly-eks

fail() { echo "FAIL: $*" >&2; exit 1; }

# 글자로 받는 AWS 조회. Windows 의 aws 는 줄 끝에 CR 을 붙이고, 없는 값은 None 으로 준다.
# MSYS_…: Git Bash 가 /orderly/… 같은 인자를 윈도 경로로 바꾸지 않게
awsq() { MSYS_NO_PATHCONV=1 aws "$@" --output text | tr -d '\r' | sed '/^None$/d'; }
tf() { local dir=$1; shift; terraform -chdir="deploy/eks/$dir" "$@"; }
tf_init() { tf "$1" init -input=false > /dev/null || fail "terraform init 실패 (deploy/eks/$1)"; }
# 상태 파일이 없거나 비었으면 빈 값
tf_resources() { [ ! -f "deploy/eks/$1/terraform.tfstate" ] || tf "$1" state list; }
# 있으면 이름, 없으면 빈 값. 조회에 실패하면 '없음'으로 보지 않고 멈추게 x=$(find_cluster) 로만 쓴다
find_cluster() { awsq eks list-clusters --query "clusters[?@=='$CLUSTER']"; }

# 조건이 참이 될 때까지: wait_until <초> <설명> <명령...>
wait_until() {
  local deadline=$(( $(date +%s) + $1 )) what=$2
  shift 2
  until "$@"; do
    [ "$(date +%s)" -lt "$deadline" ] || return 1
    echo "  기다리는 중: $what"
    sleep "${POLL_SECONDS:-15}"
  done
}

check_account() {
  [[ "$ACCOUNT" =~ ^[0-9]{12}$ ]] || fail "계정 번호 12자리를 준다: $0 <계정 번호>"
  local tool now
  for tool in "$@"; do command -v "$tool" > /dev/null || fail "$tool 이 없다"; done
  now=$(awsq sts get-caller-identity --query Account) || fail "AWS 에 로그인돼 있지 않다 (aws login, AWS_PROFILE)"
  [ "$now" = "$ACCOUNT" ] || fail "로그인한 계정($now)이 준 계정($ACCOUNT)과 다르다"
}
