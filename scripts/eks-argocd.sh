#!/usr/bin/env bash
# 이미 있는 EKS 클러스터에 ArgoCD 를 설치하고 EKS 용 app-of-apps(deploy/argocd/eks/root.yaml)를 건다 (후속 3 K-4, deploy/README.md)
# 처음 한 번만 돌린다. 그 뒤로는 main 머지 → release 워크플로(GHCR push, release/eks 이동) → ArgoCD 가 알아서 sync
#
# 준비: kubectl 이 EKS 를 가리킨다 (aws eks update-kubeconfig --name <클러스터> --region <리전>), helm, aws
#       release 워크플로가 한 번 돌아 release/eks 브랜치와 GHCR 이미지가 있다
#       ACM 인증서(클러스터와 같은 리전, *.klmin.dev)가 '발급됨' 상태다
#       AWS Load Balancer Controller 와 External Secrets 의 역할이 연결돼 있다 (deploy/README.md "처음 한 번")
#       비밀값이 파라미터 스토어에 있다 (scripts/eks-secrets.ps1, deploy/README.md "EKS 비밀값")
# 실행: EDGE_CERTIFICATE_ARN=arn:aws:acm:... scripts/eks-argocd.sh   (다시 돌릴 때는 ARN 을 빼도 앞서 넣은 값을 쓴다)
#
# sync 결과를 Discord 로 (ArgoCD Notifications, deploy/argocd/notifications.yaml): 웹훅 URL 을 환경변수로 주면 Secret 에 넣고 켠다.
#   URL 이 셸 기록에 남지 않게 입력창으로: read -rs ARGOCD_DISCORD_WEBHOOK && export ARGOCD_DISCORD_WEBHOOK && scripts/eks-argocd.sh
#   한 번 넣으면 Secret 이 남아 있으므로 다음 실행에서는 주지 않아도 켜진 채로 둔다
set -euo pipefail

ARGOCD_CHART_VERSION=${ARGOCD_CHART_VERSION:-10.18.0}
LBC_CHART_VERSION=${LBC_CHART_VERSION:-3.8.0}
NAMESPACE=${NAMESPACE:-commerce}
TIMEOUT_SECONDS=${TIMEOUT_SECONDS:-1800}

cd "$(dirname "$0")/.."

echo "== 대상 클러스터: $(kubectl config current-context)"
kubectl get nodes -o wide

if ! git ls-remote --exit-code --heads origin release/eks > /dev/null; then
  echo "FAIL: origin 에 release/eks 가 없다. main 에 머지해 release 워크플로를 먼저 돌린다 (또는 Actions 에서 수동 실행)" >&2
  exit 1
fi

ARN_PARAM=commerceValues.edge.alb.certificateArn
if [ -z "${EDGE_CERTIFICATE_ARN:-}" ]; then
  EDGE_CERTIFICATE_ARN=$(kubectl -n argocd get application commerce-saga-root \
    -o jsonpath="{.spec.source.helm.parameters[?(@.name==\"$ARN_PARAM\")].value}" 2> /dev/null || true)
fi
if [[ ! "$EDGE_CERTIFICATE_ARN" =~ ^arn:aws:acm:[a-z0-9-]+:[0-9]{12}:certificate/[a-z0-9-]+$ ]]; then
  echo "FAIL: EDGE_CERTIFICATE_ARN 에 ACM 인증서 ARN 을 준다 (.dev 는 브라우저가 https 로만 연다, deploy/README.md)" >&2
  exit 1
fi

# 인증서와 클러스터는 같은 리전이다. 클러스터 이름: arn:…:cluster/<이름> (aws) 또는 <이름>.<리전>.eksctl.io (eksctl)
region=$(cut -d: -f4 <<< "$EDGE_CERTIFICATE_ARN")
cluster=$(kubectl config view --minify -o jsonpath='{.contexts[0].context.cluster}')
cluster=${cluster##*/}
cluster=${cluster%%.*}
eks() { aws eks "$@" --region "$region" --output text | tr -d '\r'; }   # Windows 의 aws 는 줄 끝에 CR 을 붙인다
vpc=$(eks describe-cluster --name "$cluster" --query cluster.resourcesVpcConfig.vpcId)
LBC=aws-load-balancer-controller
require_role() { # namespace service-account 없으면-무엇이-안-되나
  if [ -z "$(eks list-pod-identity-associations --cluster-name "$cluster" --namespace "$1" --service-account "$2" \
    --query 'associations[].associationId')" ]; then
    echo "FAIL: ServiceAccount $1/$2 에 IAM 역할이 연결돼 있지 않다 → $3 (deploy/README.md)" >&2
    exit 1
  fi
}
require_role kube-system $LBC "ALB 를 만들 수 없다"
require_role "$NAMESPACE" external-secrets "비밀값을 읽을 수 없다"

# 차트가 읽을 파라미터가 다 있는지. 이름만 조회한다(값은 읽지 않는다). MSYS_…: Windows Git Bash 가 /orderly 를 경로로 바꾸지 않게
wanted=$(helm template commerce deploy/helm/commerce-saga -s templates/external-secrets.yaml \
  --set externalSecrets.enabled=true --set externalSecrets.provider.aws.service=ParameterStore \
  | tr -d '\r' | sed -n 's/^ *key: //p' | sort)
have=$(MSYS_NO_PATHCONV=1 aws ssm describe-parameters --region "$region" --output text --query 'Parameters[].Name' \
  --parameter-filters Key=Path,Option=Recursive,Values=/orderly/eks | tr -d '\r' | tr '\t' '\n' | sort)
missing=$(comm -23 <(printf '%s\n' "$wanted") <(printf '%s\n' "$have"))
if [ -n "$missing" ]; then
  echo "FAIL: 파라미터 스토어($region)에 비밀값이 없다. scripts/eks-secrets.ps1 을 먼저 돌린다 (deploy/README.md \"EKS 비밀값\")" >&2
  echo "$missing" >&2
  exit 1
fi

echo "== AWS Load Balancer Controller (chart $LBC_CHART_VERSION, 클러스터 $cluster)"
# Ingress 를 받는 웹훅이 먼저 떠 있어야 해서 ArgoCD 가 아니라 여기서 설치한다. 우리 Service 는 LoadBalancer 가 아니라 Service 웹훅은 끈다
helm upgrade --install $LBC $LBC --repo https://aws.github.io/eks-charts --version "$LBC_CHART_VERSION" \
  -n kube-system --wait --timeout 5m \
  --set clusterName="$cluster" --set region="$region" --set vpcId="$vpc" --set enableServiceMutatorWebhook=false > /dev/null

kubectl create namespace argocd --dry-run=client -o yaml | kubectl apply -f - > /dev/null
if [ -n "${ARGOCD_DISCORD_WEBHOOK:-}" ]; then
  # 값은 파일·명령 인자로 남기지 않고 stdin 으로 (kubectl 이 Secret 매니페스트를 만들어 바로 apply)
  kubectl -n argocd create secret generic argocd-notifications-secret \
    --from-file=discord-webhook-url=<(printf '%s' "$ARGOCD_DISCORD_WEBHOOK") --dry-run=client -o yaml \
    | kubectl apply -f - > /dev/null
fi
if [ -n "$(kubectl -n argocd get secret argocd-notifications-secret -o jsonpath='{.data.discord-webhook-url}' 2> /dev/null || true)" ]; then
  notify_args=(-f deploy/argocd/notifications.yaml)
  echo "== Discord 알림: 켬 (argocd-notifications-secret)"
else
  notify_args=(--set notifications.enabled=false)
  echo "== Discord 알림: 끔 (ARGOCD_DISCORD_WEBHOOK 없음)"
fi

echo "== ArgoCD (chart $ARGOCD_CHART_VERSION)"
# UI 는 밖으로 열지 않는다. kubectl port-forward 로 본다 (아래 안내)
helm upgrade --install argocd argo-cd --repo https://argoproj.github.io/argo-helm \
  --version "$ARGOCD_CHART_VERSION" -n argocd --create-namespace --wait --timeout 8m \
  -f deploy/argocd/values.yaml --set dex.enabled=false "${notify_args[@]}" \
  --set 'configs.params.server\.insecure=true' > /dev/null

echo "== root Application (release/eks)"
# 인증서 ARN 은 AWS 계정마다 달라 Git 에 두지 않고 root 의 parameter 로 넣는다 (MSYS_…: Windows Git Bash 가 JSON 안의 경로를 바꾸지 않게)
MSYS_NO_PATHCONV=1 kubectl patch --local -f deploy/argocd/eks/root.yaml --type json -o yaml \
  -p "[{\"op\":\"add\",\"path\":\"/spec/source/helm/parameters/-\",\"value\":{\"name\":\"$ARN_PARAM\",\"value\":\"$EDGE_CERTIFICATE_ARN\"}}]" \
  | kubectl apply -n argocd -f -

deadline=$(( $(date +%s) + TIMEOUT_SECONDS ))
while :; do
  all_ok=true
  line=""
  for app in commerce-saga-root strimzi external-secrets commerce-saga; do
    s=$(kubectl -n argocd get application "$app" -o jsonpath='{.status.sync.status} {.status.health.status}' 2> /dev/null || true)
    line="$line $app=[${s:-없음}]"
    [ "$s" = "Synced Healthy" ] || all_ok=false
  done
  $all_ok && break
  if [ "$(date +%s)" -gt "$deadline" ]; then
    echo "FAIL: ${TIMEOUT_SECONDS}초 안에 Synced·Healthy 가 아님:$line" >&2
    kubectl -n argocd get applications -o wide >&2 || true
    kubectl -n "$NAMESPACE" get pods >&2 || true
    exit 1
  fi
  echo "  기다리는 중:$line"
  sleep 20
done

kubectl -n "$NAMESPACE" get pods
lb=$(kubectl -n "$NAMESPACE" get ingress commerce-edge -o jsonpath='{.status.loadBalancer.ingress[0].hostname}')
echo
echo "OK: 배포 완료 (revision $(kubectl -n argocd get application commerce-saga -o jsonpath='{.status.sync.revision}'))"
echo "  ALB:    $lb  (프라이빗. 브라우저로는 열리지 않는다)"
echo "  다음:   CloudFront 와 화면 파일 (deploy/eks/cdn/README.md) → https://app-eks.klmin.dev"
echo "  ArgoCD: kubectl -n argocd port-forward svc/argocd-server 8443:80  → http://localhost:8443"
echo "          admin 비밀번호: kubectl -n argocd get secret argocd-initial-admin-secret -o jsonpath='{.data.password}' | base64 -d"
