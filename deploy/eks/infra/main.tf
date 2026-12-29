# EKS 클러스터와 VPC. 쓸 때 켜고 다 쓰면 지운다 (deploy/eks/README.md)
#
# 앱·ALB·디스크는 여기 없다: ArgoCD 와 클러스터 안 컨트롤러가 만든다 → 끌 때는 scripts/eks-down.sh 가 그것부터 지운다.
# IAM 역할은 콘솔에서 한 번 만든 것과 ../base 의 것을 이름으로 읽는다

terraform {
  required_version = ">= 1.9"

  required_providers {
    aws = {
      source  = "hashicorp/aws"
      version = "~> 6.0"
    }
  }
}

provider "aws" {
  region = var.region
  # 다른 계정(회사 등)에 만들지 않게 막는다
  allowed_account_ids = [var.account_id]

  default_tags {
    tags = {
      Project   = var.name
      ManagedBy = "terraform"
    }
  }
}
