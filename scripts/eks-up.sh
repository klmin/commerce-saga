#!/usr/bin/env bash
# EKS 를 켠다: 남는 것(base) → VPC·클러스터(infra) → 앱(eks-argocd.sh) → CloudFront(cdn). 켜 두면 하루 약 10달러 (deploy/eks/README.md)
# 도중에 멈추면 원인을 고치고 다시 실행한다. 이미 된 것은 그대로 둔다
#
# 준비: aws(로그인)·terraform·kubectl·helm·git, 최신 main, 처음 한 번 할 일(README)
# 실행: scripts/eks-up.sh <AWS 계정 번호>
#   EDGE_CERTIFICATE_ARN: ALB 인증서를 직접 고를 때만 (기본: 서울의 *.klmin.dev)
set -euo pipefail

cd "$(dirname "$0")/.."
# shellcheck source=scripts/lib/eks.sh
. scripts/lib/eks.sh
check_account aws terraform kubectl helm git

# --- 요금이 나가기 전에 빠진 것을 찾는다 ---
certificate() { awsq acm list-certificates --region "$1" --certificate-statuses ISSUED --query "CertificateSummaryList[?DomainName=='*.klmin.dev'].CertificateArn | [0]"; }
export EDGE_CERTIFICATE_ARN=${EDGE_CERTIFICATE_ARN:-$(certificate "$AWS_REGION")}
[ -n "$EDGE_CERTIFICATE_ARN" ] || fail "$AWS_REGION 에 발급된 *.klmin.dev 인증서가 없다 (ALB)"
[ -n "$(certificate us-east-1)" ] || fail "us-east-1 에 발급된 *.klmin.dev 인증서가 없다 (CloudFront)"
[ -n "$(awsq ssm get-parameter --name /orderly/eks/db/postgres-password --query Parameter.Name)" ] \
  || fail "파라미터 스토어에 비밀값이 없다. scripts/eks-secrets.ps1 을 먼저 실행한다"

# 버킷 이름은 앱 설정이 정한다 (이미지와 로그가 같은 버킷)
bucket=$(sed -nE 's/^ +bucket: *([a-z0-9.-]+).*/\1/p' deploy/argocd/apps/values-eks.yaml | sort -u)
[[ "$bucket" =~ ^[a-z0-9.-]+$ ]] || fail "values-eks.yaml 의 버킷 이름이 하나가 아니다: $bucket"

for dir in base infra cdn; do tf_init "$dir"; done
infra=$(tf_resources infra)
cluster=$(find_cluster)
if [ -z "$infra" ] && [ -n "$cluster" ]; then
  fail "클러스터 $CLUSTER 가 이미 있는데 deploy/eks/infra 의 상태 파일에 없다 (README '상태 파일')"
fi

echo "== 1/4 남는 것: 버킷 $bucket, 비밀값 읽기 역할"
tf base apply -var account_id="$ACCOUNT" -var bucket="$bucket"

echo "== 2/4 VPC 와 클러스터 (15~20분. yes 를 넣으면 요금이 나가기 시작한다)"
tf infra apply -var account_id="$ACCOUNT"

echo "== 3/4 앱 (10~20분)"
aws eks update-kubeconfig --name "$CLUSTER" --region "$AWS_REGION"
kubectl apply -f deploy/eks/storage-class.yaml
bash scripts/eks-argocd.sh
aws elbv2 wait load-balancer-available --names "$ALB"

echo "== 4/4 CloudFront (10분 안팎)"
tf cdn apply -input=false -auto-approve -var account_id="$ACCOUNT"

cat <<MSG

OK: 켜졌다. 남은 두 가지:
  1. 화면 올리기 (AWS 콘솔 서울의 CloudShell)
     git clone --depth 1 -b release/eks https://github.com/klmin/commerce-saga.git && cd commerce-saga
     bash deploy/ec2/upload-screens.sh $(tf cdn output -raw screens_bucket) ghcr.io/klmin/commerce-saga deploy/argocd/apps/release-tags.yaml
  2. DNS: app-eks · admin-eks · auth-eks 를 CNAME(프록시 끔)으로 $(tf cdn output -raw cname_target)
다 쓰면: scripts/eks-down.sh $ACCOUNT
MSG
