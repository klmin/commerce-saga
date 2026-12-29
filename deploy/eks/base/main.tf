# EKS 를 껐다 켜도 남는 것: 저장소 버킷과 비밀값 읽기 역할 (deploy/eks/README.md)
#
# 켤 때마다 만들고 지우는 것(infra·cdn)과 상태를 나눈다. 버킷 이름은 지운 직후 다시 못 쓸 수 있어 함께 지우면 다음에 못 켠다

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

# 상품 이미지(products/)와 Loki·Tempo(eks-loki/·eks-tempo/). 암호화(SSE-S3)는 S3 기본값
resource "aws_s3_bucket" "data" {
  bucket = var.bucket

  lifecycle {
    prevent_destroy = true
  }
}

resource "aws_s3_bucket_public_access_block" "data" {
  bucket                  = aws_s3_bucket.data.id
  block_public_acls       = true
  block_public_policy     = true
  ignore_public_acls      = true
  restrict_public_buckets = true
}

# External Secrets 가 파라미터 스토어의 /orderly/eks/ 만 읽는다. 값은 여기서 다루지 않는다(상태 파일에 남지 않게)
data "aws_iam_policy_document" "assume" {
  statement {
    actions = ["sts:AssumeRole", "sts:TagSession"]
    principals {
      type        = "Service"
      identifiers = ["pods.eks.amazonaws.com"]
    }
  }
}

data "aws_iam_policy_document" "secrets" {
  statement {
    actions   = ["ssm:GetParameter"]
    resources = ["arn:aws:ssm:${var.region}:${var.account_id}:parameter/orderly/eks/*"]
  }
}

resource "aws_iam_role" "secrets" {
  name               = "orderly-external-secrets"
  assume_role_policy = data.aws_iam_policy_document.assume.json
}

resource "aws_iam_role_policy" "secrets" {
  name   = "read-parameters"
  role   = aws_iam_role.secrets.id
  policy = data.aws_iam_policy_document.secrets.json
}
