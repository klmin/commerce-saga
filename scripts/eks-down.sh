#!/usr/bin/env bash
# EKS 를 끈다: CloudFront(cdn) → 앱·ALB·디스크 → 클러스터·VPC(infra) → 남은 것 확인 (deploy/eks/README.md)
# DB 의 회원·주문이 모두 지워진다. 버킷·역할(base)과 파라미터는 남긴다. 도중에 멈추면 다시 실행한다
#
# ALB·보안 그룹·EBS 볼륨은 클러스터 안의 컨트롤러가 만든 것이라 Terraform 이 모른다. 컨트롤러가 살아 있을 때 먼저 지우고
# 사라진 것을 확인한 뒤에만 클러스터를 지운다. 아니면 VPC 가 안 지워지거나 요금이 계속 나간다
#
# 실행: scripts/eks-down.sh <AWS 계정 번호>
set -euo pipefail

cd "$(dirname "$0")/.."
# shellcheck source=scripts/lib/eks.sh
. scripts/lib/eks.sh
check_account aws terraform kubectl

tf_init cdn
tf_init infra
cdn=$(tf_resources cdn)
infra=$(tf_resources infra)
cluster=$(find_cluster)

vpc=""
if grep -qx aws_vpc.this <<< "$infra"; then
  vpc=$(tf infra state show -no-color aws_vpc.this | sed -nE 's/^ +id += "(vpc-[0-9a-z]+)".*/\1/p')
  [ -n "$vpc" ] || fail "deploy/eks/infra 의 상태 파일에서 VPC 를 읽지 못했다"
fi
if [ -n "$cluster" ]; then
  cluster_vpc=$(awsq eks describe-cluster --name "$CLUSTER" --query cluster.resourcesVpcConfig.vpcId)
  [ "$cluster_vpc" = "$vpc" ] || fail "클러스터 $CLUSTER 는 이 폴더의 상태 파일로 만든 것이 아니다 (README '상태 파일')"
fi

count() { grep -c . <<< "$1" || true; }
echo "== 지울 것 (계정 $ACCOUNT, $AWS_REGION)"
echo "  CloudFront 와 화면 버킷: 상태 파일의 $(count "$cdn")개"
echo "  클러스터: ${cluster:-없음} (안의 DB·회원·주문 포함)"
echo "  VPC: ${vpc:-없음}. 클러스터와 네트워크는 상태 파일의 $(count "$infra")개"
echo "== 남길 것: 상품 이미지·로그 버킷, IAM 역할, 인증서, SES, 파라미터 스토어"
read -r -p "지우려면 $CLUSTER 를 입력한다: " answer || true
[ "${answer:-}" = "$CLUSTER" ] || fail "취소했다. 지운 것은 없다"

echo "== 1/4 CloudFront (VPC 오리진이 ALB 와 VPC 를 붙잡고 있어 가장 먼저)"
if [ -n "$cdn" ]; then
  tf cdn destroy -input=false -auto-approve -var account_id="$ACCOUNT"
fi
origins=$(awsq cloudfront list-vpc-origins --query "VpcOriginList.Items[?starts_with(Name, '$ALB-')].Id")
[ -z "$origins" ] || fail "VPC 오리진이 남았다: $origins. CloudFront 콘솔에서 배포와 VPC 오리진을 지우고 다시 실행한다"

# 조회 명령의 결과가 비었는가. 조회에 실패하면 거짓
gone() { local found; found=$("$@") && [ -z "$found" ]; }
albs() { awsq elbv2 describe-load-balancers --query "LoadBalancers[?VpcId=='$vpc'].LoadBalancerName"; }
# 태그는 deploy/eks/storage-class.yaml 이 붙인다 (같은 계정의 다른 클러스터 볼륨은 보지 않는다)
volumes() { awsq ec2 describe-volumes --filters "Name=tag:orderly/cluster,Values=$CLUSTER" --query "Volumes[].VolumeId"; }
groups() { awsq ec2 describe-security-groups --filters "Name=vpc-id,Values=$vpc" "$1" --query "SecurityGroups[].GroupId"; }

echo "== 2/4 앱, ALB, 디스크"
if [ -n "$cluster" ]; then
  # 지금 kubectl 이 어디를 가리키든 이 클러스터만 본다
  kubeconfig=$(mktemp)
  trap 'rm -f "$kubeconfig"' EXIT
  export KUBECONFIG=$kubeconfig
  if command -v cygpath > /dev/null; then KUBECONFIG=$(cygpath -m "$kubeconfig"); fi
  aws eks update-kubeconfig --name "$CLUSTER" --region "$AWS_REGION" --kubeconfig "$KUBECONFIG" > /dev/null

  has_crd() { local found; found=$(kubectl get crd "$1" --ignore-not-found -o name) || fail "클러스터에 연결하지 못했다"; [ -n "$found" ]; }
  # 전부 지우고 사라질 때까지 기다린다. CRD 가 없으면(설치 전에 멈춤) 넘어간다
  delete_all() { # 네임스페이스, CRD
    if has_crd "$2"; then kubectl -n "$1" delete "$2" --all --timeout=5m; fi
  }

  # ArgoCD 가 지운 것을 되살리지 않게 Application 부터. root 가 자식을 되살리므로 root 가 먼저
  if has_crd applications.argoproj.io; then
    kubectl -n argocd delete applications.argoproj.io commerce-saga-root --ignore-not-found --timeout=2m
    kubectl -n argocd delete applications.argoproj.io --all --timeout=5m
  fi
  # 아래는 컨트롤러가 finalizer 를 떼어 준다. 네임스페이스와 함께 지우면 컨트롤러가 먼저 사라져 멈출 수 있다
  kubectl -n commerce delete ingress --all --timeout=10m
  delete_all commerce kafkatopics.kafka.strimzi.io
  delete_all commerce externalsecrets.external-secrets.io
  delete_all commerce secretstores.external-secrets.io
  kubectl delete namespace commerce --ignore-not-found --timeout=15m

  wait_until 600 "디스크(PV) 삭제" gone kubectl get pv -o name || fail "디스크가 남았다: kubectl get pv"
fi
if [ -n "$vpc" ]; then
  wait_until 600 "ALB 삭제" gone albs || fail "$vpc 에 로드 밸런서가 남았다. EC2 콘솔에서 지우고 다시 실행한다"
  wait_until 300 "ALB 보안 그룹 삭제" gone groups "Name=tag:elbv2.k8s.aws/cluster,Values=$CLUSTER" \
    || fail "$vpc 에 로드 밸런서 컨트롤러의 보안 그룹이 남았다. EC2 콘솔에서 지우고 다시 실행한다"
fi
wait_until 300 "EBS 볼륨 삭제" gone volumes || fail "EBS 볼륨이 남았다. EC2 콘솔 → 볼륨에서 지우고 다시 실행한다 (두면 요금이 나간다)"

echo "== 3/4 클러스터와 VPC (15분 안팎)"
if [ -n "$infra" ]; then
  # CloudFront 가 VPC 오리진용으로 만든 보안 그룹이 남으면 VPC 를 못 지운다. 스스로 사라지기를 기다리고 남으면 지워 본다
  cloudfront='Name=group-name,Values=CloudFront-VPCOrigins-Service-SG*'
  if [ -n "$vpc" ] && ! wait_until "${CLOUDFRONT_GROUP_WAIT:-180}" "CloudFront 보안 그룹 삭제" gone groups "$cloudfront"; then
    for group in $(groups "$cloudfront"); do
      aws ec2 delete-security-group --group-id "$group" > /dev/null || echo "  $group 을 못 지웠다. VPC 삭제가 막히면 콘솔에서 지우고 다시 실행한다"
    done
  fi
  tf infra destroy -input=false -auto-approve -var account_id="$ACCOUNT"
fi

echo "== 4/4 남은 것 확인"
left=""
check() { # 이름, 조회 명령
  local what=$1 found
  shift
  found=$("$@") || fail "$what 조회 실패. 남은 것이 있는지 콘솔에서 확인한다"
  [ -z "$found" ] || left+="  $what: $found"$'\n'
}
check 클러스터 find_cluster
check 서버 awsq ec2 describe-instances --filters "Name=tag:eks:cluster-name,Values=$CLUSTER" Name=instance-state-name,Values=pending,running,stopping,stopped --query "Reservations[].Instances[].InstanceId"
check 디스크 volumes
check 로드밸런서 awsq elbv2 describe-load-balancers --query "LoadBalancers[?LoadBalancerName=='$ALB'].LoadBalancerName"
check VPC awsq ec2 describe-vpcs --filters "Name=tag:Project,Values=$ALB" --query "Vpcs[].VpcId"
[ -z "$left" ] || fail "남은 것이 있다. 콘솔에서 확인한다"$'\n'"$left"
echo "OK: 모두 지워졌다. Cloudflare 의 app-eks · admin-eks · auth-eks 레코드도 지운다 (app · admin · auth 와 _ 로 시작하는 것은 둔다)"
