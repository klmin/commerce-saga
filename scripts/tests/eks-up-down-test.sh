#!/usr/bin/env bash
# scripts/eks-down.sh·eks-up.sh 의 순서와 멈추는 조건. 가짜 aws·kubectl·terraform 으로 돈다: bash scripts/tests/eks-up-down-test.sh
set -euo pipefail
root=$(cd "$(dirname "$0")/../.." && pwd)
WORK=$(mktemp -d)
trap 'rm -rf "${WORK:?}"' EXIT
export CALLS="$WORK/calls" S="$WORK/state"
mkdir -p "$WORK/bin" "$WORK/repo/scripts/lib" "$WORK/repo/deploy/eks/"{base,infra,cdn} "$WORK/repo/deploy/argocd/apps"
cp "$root"/scripts/eks-{up,down}.sh "$WORK/repo/scripts/"
cp "$root/scripts/lib/eks.sh" "$WORK/repo/scripts/lib/"
cp "$root/deploy/argocd/apps/values-eks.yaml" "$WORK/repo/deploy/argocd/apps/"
# shellcheck disable=SC2016  # 가짜 스크립트가 실행될 때 편다
echo 'echo "eks-argocd $EDGE_CERTIFICATE_ARN" >> "$CALLS"' > "$WORK/repo/scripts/eks-argocd.sh"

# 상태는 $S 의 파일: cluster(이름), cluster-vpc, alb, volume, group, origin, vpc. 없으면 빈 값
cat > "$WORK/bin/aws" <<'AWS'
#!/usr/bin/env bash
echo "aws $*" >> "$CALLS"
show() { if [ -f "$S/$1" ]; then printf '%s\r\n' "$(cat "$S/$1")"; else printf 'None\r\n'; fi; }
[ ! -f "$S/fail-$2" ] || exit 255
case "$1 $2" in
  'sts get-caller-identity') printf '111111111111\r\n' ;;
  'eks list-clusters') show cluster ;;
  'eks describe-cluster') show cluster-vpc ;;
  'cloudfront list-vpc-origins') show origin ;;
  'elbv2 describe-load-balancers') show alb ;;
  'ec2 describe-volumes') case "$*" in *tag:orderly/cluster,Values=orderly*) show volume ;; *) echo vol-other ;; esac ;;
  'ec2 describe-vpcs') show vpc ;;
  'ec2 describe-security-groups') case "$*" in *CloudFront*) show cf-group ;; *) show group ;; esac ;;
  'ec2 delete-security-group') rm "$S/cf-group" ;;
  'ec2 describe-instances') echo None ;;
  'acm list-certificates') show "cert-$4" ;;
  'ssm get-parameter') show parameter ;;
  'eks update-kubeconfig' | 'elbv2 wait') ;;
  *) echo "모르는 호출: $*" >&2; exit 1 ;;
esac
AWS
cat > "$WORK/bin/terraform" <<'TF'
#!/usr/bin/env bash
dir=${1##*/}
echo "terraform $dir ${*:2}" >> "$CALLS"
case "$2 ${3:-}" in
  'state list') cat "$WORK_REPO/deploy/eks/$dir/terraform.tfstate" ;;
  'state show') printf '    default_route_table_id = "rtb-1"\n    id                     = "vpc-1"\n' ;;
  'destroy '*) : > "$WORK_REPO/deploy/eks/$dir/terraform.tfstate"
    case "$dir" in cdn) rm -f "$S/origin" ;; infra) rm -f "$S/cluster" "$S/vpc" ;; esac ;;
  'output '*) echo "$4" ;;
esac
TF
cat > "$WORK/bin/kubectl" <<'K'
#!/usr/bin/env bash
echo "kubectl $*" >> "$CALLS"
case "$*" in
  'get crd '*) [ -f "$S/no-crd" ] || echo crd ;;
  *'delete ingress '*) [ -f "$S/stuck-alb" ] || rm -f "$S/alb" "$S/group" ;;
  'delete namespace '*) [ -f "$S/stuck-volume" ] || rm -f "$S/volume" ;;
  'get pv '*) if [ -f "$S/volume" ]; then echo pv/a; fi ;;
esac
K
for tool in helm git; do printf '#!/bin/sh\n' > "$WORK/bin/$tool"; done
chmod +x "$WORK/bin/"*
export WORK_REPO="$WORK/repo" PATH="$WORK/bin:$PATH" POLL_SECONDS=0 CLOUDFRONT_GROUP_WAIT=0

running() { # 켜져 있는 상태
  rm -rf "$S"; mkdir "$S"; : > "$CALLS"
  echo orderly > "$S/cluster"; echo vpc-1 > "$S/cluster-vpc"; echo vpc-1 > "$S/vpc"; echo vo-1 > "$S/origin"
  echo orderly-eks > "$S/alb"; echo vol-1 > "$S/volume"; echo sg-1 > "$S/group"
  echo aws_cloudfront_distribution.this > "$WORK_REPO/deploy/eks/cdn/terraform.tfstate"
  printf 'aws_eks_cluster.this\naws_vpc.this\n' > "$WORK_REPO/deploy/eks/infra/terraform.tfstate"
}
down() { bash "$WORK_REPO/scripts/eks-down.sh" "${2:-111111111111}" <<< "$1" > "$WORK/out" 2>&1; }
up() { bash "$WORK_REPO/scripts/eks-up.sh" 111111111111 > "$WORK/out" 2>&1; }
bad() { echo "FAIL: $*" >&2; cat "$WORK/out" "$CALLS" >&2; exit 1; }
said() { grep -qF -- "$1" "$WORK/out" || bad "출력에 없음: $1"; }
not_called() { if grep -qE -- "$1" "$CALLS"; then bad "$2"; fi; }
nothing_deleted() { not_called 'destroy|delete' "$1: 지웠다"; }
in_order() { # 적은 순서대로 불렸는가
  local last=0 line want
  for want in "$@"; do
    line=$(grep -nF -- "$want" "$CALLS" | tail -n 1 | cut -d: -f1 || true)
    if [ -z "$line" ] || [ "$line" -le "$last" ]; then bad "순서가 다름: $want"; fi
    last=$line
  done
}

running; echo sg-2 > "$S/cf-group"
down orderly || bad "끄기 실패"
in_order 'terraform cdn destroy' 'cloudfront list-vpc-origins' 'delete applications.argoproj.io commerce-saga-root' \
  'delete applications.argoproj.io --all' 'delete ingress' 'delete kafkatopics' 'delete externalsecrets' 'delete secretstores' \
  'delete namespace commerce' 'kubectl get pv' 'delete-security-group --group-id sg-2' 'terraform infra destroy' 'ec2 describe-vpcs'
not_called 'terraform base' "남길 것(base)을 건드렸다"
said 'OK: 모두 지워졌다'

: > "$CALLS"
down orderly || bad "다 지운 뒤 다시 실행하면 통과해야 한다"
nothing_deleted "다시 실행"

running; if down orderly 222222222222; then bad "다른 계정인데 진행"; fi
nothing_deleted "다른 계정"
running; if down no; then bad "확인 없이 진행"; fi
nothing_deleted "확인 거절"
running; echo vpc-9 > "$S/cluster-vpc"; if down orderly; then bad "다른 클러스터인데 진행"; fi
nothing_deleted "다른 클러스터"
running; rm "$WORK_REPO/deploy/eks/infra/terraform.tfstate"; if down orderly; then bad "상태 파일 없이 진행"; fi
nothing_deleted "상태 파일 없음"
running; touch "$S/fail-list-clusters"; if down orderly; then bad "조회 실패를 '없음'으로 봤다"; fi
nothing_deleted "조회 실패"

running; touch "$S/no-crd"; down orderly || bad "앱을 올리기 전에 멈춘 클러스터도 끌 수 있어야 한다"
not_called 'delete kafkatopics' "없는 CRD 를 지우려 했다"

# 정리를 확인하지 못하면 클러스터를 지우지 않는다: 남았을 때, 조회가 실패할 때
sed -i -E 's/wait_until [36]00/wait_until 0/' "$WORK_REPO/scripts/eks-down.sh"
for problem in stuck-alb stuck-volume fail-describe-load-balancers fail-describe-volumes; do
  running; touch "$S/$problem"; if down orderly; then bad "$problem 인데 진행"; fi
  not_called 'infra destroy' "$problem 인데 클러스터를 지웠다"
  in_order 'delete ingress' 'delete namespace commerce'
done

# 켜기: 빠진 것이 있으면 아무것도 만들기 전에 멈춘다
off() {
  running; rm -f "$S"/* "$WORK_REPO"/deploy/eks/*/terraform.tfstate
  echo arn:seoul > "$S/cert-ap-northeast-2"; echo arn:us > "$S/cert-us-east-1"; echo p > "$S/parameter"
}
off; up || bad "켜기 실패"
in_order 'terraform base apply -var account_id=111111111111 -var bucket=klmin-orderly-eks' 'terraform infra apply' 'eks update-kubeconfig' \
  'kubectl apply -f deploy/eks/storage-class.yaml' 'eks-argocd arn:seoul' 'elbv2 wait' 'terraform cdn apply'
for missing in cert-ap-northeast-2 cert-us-east-1 parameter; do
  off; rm "$S/$missing"; if up; then bad "$missing 없이 진행"; fi
  not_called apply "$missing 없이 만들었다"
done
off; echo orderly > "$S/cluster"; if up; then bad "상태 파일에 없는 클러스터 위에 만들었다"; fi
not_called apply "상태 파일 없이 만들었다"

# 끄기가 볼륨을 찾는 태그를 StorageClass 가 붙인다
grep -q 'tagSpecification_1: "orderly/cluster=orderly"' "$root/deploy/eks/storage-class.yaml" || { echo "FAIL: 볼륨 태그가 다르다" >&2; exit 1; }

echo "OK: eks-up·eks-down"
