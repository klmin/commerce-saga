# EKS 켜고 끄기 ([ADR 0068](../../docs/adr/0068-eks-terraform-lifecycle.md))

켜 두면 **하루 약 10달러**(클러스터 2.4, t3.large 2대 5, ALB·디스크·공인 IP 1~2)가 나간다. 볼 때만 켜고 그날 끈다.

| 폴더 | 만드는 것 | 언제 지우나 |
|---|---|---|
| [`base/`](base) | 저장소 버킷(`klmin-orderly-eks`, 비공개), 비밀값 읽기 역할(`orderly-external-secrets`) | **남긴다** (요금 거의 없음) |
| [`infra/`](infra) | VPC(10.0.0.0/16, 가용 영역 2개, NAT 없음), EKS `orderly` 1.35, t3.large 2대, 애드온 5개, Pod Identity 연결 5개 | 끌 때마다 |
| [`cdn/`](cdn/README.md) | CloudFront, 화면 버킷, ALB 로 가는 VPC 오리진 | 끌 때마다 |

앱은 ArgoCD 가, ALB 와 디스크(EBS)는 클러스터 안 컨트롤러가 만든다. 그래서 Terraform 만으로는 다 지워지지 않고, 끄기 스크립트가 먼저 정리한다.

## 처음 한 번

- PC: AWS CLI, Terraform, kubectl, Helm, Git for Windows
- ACM 인증서 `*.klmin.dev` 두 장(서울, `us-east-1`), SES([deploy/README.md](../README.md) "EKS 이메일 인증")
- IAM 역할 7개. Terraform 은 이름으로 읽기만 하고, 하나라도 없으면 아무것도 만들기 전에 멈춘다

  | 역할 | 신뢰 대상 | 정책 |
  |---|---|---|
  | `orderly-cluster` | `eks.amazonaws.com` | AmazonEKSClusterPolicy |
  | `orderly-node` | `ec2.amazonaws.com` | AmazonEKSWorkerNodePolicy, AmazonEKS_CNI_Policy, AmazonEC2ContainerRegistryPullOnly |
  | `orderly-ebs-csi` | `pods.eks.amazonaws.com` | AmazonEBSCSIDriverPolicyV2 |
  | `orderly-lbc` | `pods.eks.amazonaws.com` | [AWS Load Balancer Controller 정책 v3.8.0](https://raw.githubusercontent.com/kubernetes-sigs/aws-load-balancer-controller/v3.8.0/docs/install/iam_policy.json) |
  | `orderly-ses`, `orderly-images`, `orderly-observability` | `pods.eks.amazonaws.com` | [deploy/README.md](../README.md) |

- `orderly-external-secrets` 역할과 Pod Identity 연결은 **손으로 만들지 않는다.** `base` 와 `infra` 가 만든다
- 비밀값은 파라미터 스토어에 한 번 넣는다. 값은 Terraform 이 다루지 않아 상태 파일에 남지 않는다

  ```powershell
  powershell -ExecutionPolicy Bypass -File scripts\eks-secrets.ps1 -AwsProfile personal
  ```

## 켜기 (Windows PowerShell, 저장소 폴더에서)

```powershell
git switch main
git pull
powershell -ExecutionPolicy Bypass -File scripts\eks.ps1 up -AccountId <계정 번호> -AwsProfile <프로필>
```

`base` 와 `infra` 의 계획을 보여 주고 각각 `yes` 를 묻는다. **두 번째 `yes` 부터 요금이 나간다.** 앱과 CloudFront 는 묻지 않고 이어서 한다. 끝나면 남은 두 가지를 값까지 넣어 알려 준다: CloudShell 에서 화면 올리기, Cloudflare CNAME 3개.

도중에 멈추면 원인을 고치고 같은 명령을 다시 실행한다. 리눅스·맥은 `scripts/eks-up.sh <계정 번호>`.

## 끄기

```powershell
powershell -ExecutionPolicy Bypass -File scripts\eks.ps1 down -AccountId <계정 번호> -AwsProfile <프로필>
```

지울 것을 보여 주고 클러스터 이름을 입력받은 뒤 CloudFront → 앱·ALB·디스크 → 클러스터·VPC 순서로 지우고 남은 것이 없는지 확인한다. **DB 의 회원·주문도 지워진다.** ALB·보안 그룹·디스크가 사라진 것을 확인하지 못하면 클러스터를 지우지 않고 멈춘다(먼저 지우면 요금이 계속 나가거나 VPC 가 안 지워진다). 마지막에 `OK: 모두 지워졌다` 가 나와야 끝난 것이다. 그 뒤 Cloudflare 의 `-eks` 레코드 3개를 지운다.

## 상태 파일

`deploy/eks/*/terraform.tfstate` 는 **켠 PC 의 그 폴더에만** 있고 Git 에 올리지 않는다. 켠 폴더에서 끈다. 켜 둔 동안 폴더를 지우거나 `git clean -x` 를 하지 않는다. 잃으면 스크립트가 알아채고 멈춘다.

- `cdn`·`infra` 를 잃음: 콘솔에서 지운다. CloudFront 배포 → VPC 오리진 → 함수 2개·캐시 정책·OAC·화면 버킷 → (kubectl) Application·Ingress·`commerce` 네임스페이스 → 노드 그룹 → 클러스터 → VPC
- `base` 를 잃음: 남아 있는 것을 다시 등록한다
  ```powershell
  terraform "-chdir=deploy/eks/base" init
  terraform "-chdir=deploy/eks/base" import -var account_id=<계정 번호> aws_s3_bucket.data klmin-orderly-eks
  terraform "-chdir=deploy/eks/base" import -var account_id=<계정 번호> aws_iam_role.secrets orderly-external-secrets
  ```

## 버킷 이름 바꾸기

지운 이름은 바로 다시 못 쓰거나 다른 사람이 먼저 가져갈 수 있다(켤 때 `BucketAlreadyExists`·`OperationAborted`). 뒤의 것이면 한 시간쯤 뒤 다시 해 보고, 안 되면 이름을 바꾼다.

1. `deploy/argocd/apps/values-eks.yaml` 의 `bucket` 두 곳을 같은 이름으로. 켜기 스크립트가 여기서 이름을 읽는다. ArgoCD 는 `release/eks` 를 보므로 **머지하고 release 가 끝난 뒤** 켠다
2. IAM 역할 `orderly-images`·`orderly-observability` 의 정책에 적힌 버킷 이름(콘솔)
