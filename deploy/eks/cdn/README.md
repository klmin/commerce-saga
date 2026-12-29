# EKS 앞단 (CloudFront + S3 + 프라이빗 ALB)

```
브라우저 → CloudFront ─ 화면       → S3 (비공개)
                     └ /api·로그인 → ALB (프라이빗, VPC 오리진) → EKS 의 gateway · auth-service
```

EC2 와 같은 구성(ADR [0039](../../../docs/adr/0039-ec2-screens-cloudfront-s3.md)·[0042](../../../docs/adr/0042-ec2-edge-single-cloudfront-no-caddy.md))이고 ALB 만 인터넷에 열지 않는다. ALB 는 여기서 만들지 않는다: 클러스터의 AWS Load Balancer Controller 가 만든 것을 이름(`orderly-eks`)으로 찾는다.

`scripts/eks-up.sh`·`eks-down.sh` 가 아래를 순서에 맞춰 부른다([켜고 끄기](../README.md)). 여기만 따로 다룰 때 쓴다.

## 켜기 (클러스터에 앱이 뜬 뒤)

준비: `us-east-1`(버지니아 북부)에 발급된 `*.klmin.dev` ACM 인증서. CloudFront 는 이 리전의 인증서만 쓴다. ALB 용(클러스터 리전) 인증서와 별개다

1. CloudFront 와 버킷
   ```bash
   cd deploy/eks/cdn
   terraform init
   terraform apply -var account_id=<계정 번호>
   ```
2. 화면 파일. release 가 GHCR 에 올린 이미지에서 꺼내 올린다(Docker 필요)
   ```bash
   cd ../../..
   git show origin/release/eks:deploy/argocd/apps/release-tags.yaml > /tmp/release-tags.yaml
   deploy/ec2/upload-screens.sh "$(terraform -chdir=deploy/eks/cdn output -raw screens_bucket)" ghcr.io/klmin/commerce-saga /tmp/release-tags.yaml
   ```
   화면이 바뀐 release 뒤에는 이 단계만 다시 한다(EC2 와 달리 자동으로 올리지 않는다)
3. DNS: `app-eks`·`admin-eks`·`auth-eks` 를 `terraform output cname_target` 으로 CNAME (Cloudflare 는 프록시 끔)

## 끄기 (클러스터를 지우기 전에)

VPC 오리진이 ALB 와 VPC 를 붙잡고 있으므로 **여기부터** 지운다.

```bash
terraform -chdir=deploy/eks/cdn destroy -var account_id=<계정 번호>
```

그다음 앱(Ingress → ALB), 클러스터, VPC 순서. 화면 버킷은 파일까지 지워진다(다시 올리면 된다).

tfstate 는 로컬 파일이다. 지우면 `destroy` 를 못 하고 콘솔에서 하나씩 지워야 한다.
