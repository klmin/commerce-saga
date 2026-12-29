# EKS 앞단: CloudFront 배포 하나 → (화면: S3, 서버 경로: 프라이빗 ALB) (deploy/eks/cdn/README.md)
#
# EC2(deploy/ec2/terraform/cdn.tf, ADR 0039·0042)와 같은 구성이고 ALB 만 다르다: 인터넷에 열지 않고 CloudFront VPC 오리진으로 부른다.
# ALB 는 클러스터의 AWS Load Balancer Controller 가 만든다(차트 templates/edge-alb.yaml) → 이름으로 찾는다.
# 경로 목록은 EC2 의 cdn.tf 와 같다(CI 가 비교한다)

terraform {
  required_version = ">= 1.9"

  required_providers {
    aws = {
      source  = "hashicorp/aws"
      version = "~> 6.0"
    }
  }
}

locals {
  tags = {
    Project   = var.name
    ManagedBy = "terraform"
  }

  # 도메인 → 버킷의 화면 폴더 (spa-index.js 의 FOLDERS)
  screen_folders = {
    (var.domains.web)   = "web"
    (var.domains.admin) = "admin"
    (var.domains.auth)  = "auth"
  }

  scg_paths = ["/api/*", "/oauth2/authorization/*", "/login/oauth2/code/*", "/logout"]
  sas_paths = ["/oauth2/*", "/.well-known/*", "/userinfo", "/connect/logout", "/login", "/signup", "/csrf", "/sessions", "/sessions/*", "/account/*", "/social/*"]

  functions = "${path.module}/../../ec2/terraform"
}

provider "aws" {
  region = var.region
  # 다른 계정(회사 등)에 만들지 않게 막는다
  allowed_account_ids = [var.account_id]

  default_tags {
    tags = local.tags
  }
}

# CloudFront 인증서는 us-east-1 에만 둘 수 있다
provider "aws" {
  alias               = "us_east_1"
  region              = "us-east-1"
  allowed_account_ids = [var.account_id]
}

data "aws_acm_certificate" "cloudfront" {
  provider = aws.us_east_1

  domain      = var.certificate_domain
  statuses    = ["ISSUED"]
  most_recent = true
}

data "aws_lb" "edge" {
  name = var.alb_name
}

# --- S3: 비공개 버킷 하나, 화면마다 폴더(web/·admin/·auth/). CloudFront(OAC)만 읽는다 ---

resource "aws_s3_bucket" "screens" {
  bucket = "${var.name}-screens-${var.account_id}"
  # 화면 파일은 GHCR 이미지에서 언제든 다시 올린다 (deploy/ec2/upload-screens.sh)
  force_destroy = true
}

resource "aws_s3_bucket_public_access_block" "screens" {
  bucket                  = aws_s3_bucket.screens.id
  block_public_acls       = true
  block_public_policy     = true
  ignore_public_acls      = true
  restrict_public_buckets = true
}

# ListBucket 이 있어야 없는 파일이 403 이 아니라 404 다
data "aws_iam_policy_document" "screens" {
  statement {
    actions   = ["s3:GetObject", "s3:ListBucket"]
    resources = [aws_s3_bucket.screens.arn, "${aws_s3_bucket.screens.arn}/*"]
    principals {
      type        = "Service"
      identifiers = ["cloudfront.amazonaws.com"]
    }
    condition {
      test     = "StringEquals"
      variable = "AWS:SourceArn"
      values   = [aws_cloudfront_distribution.this.arn]
    }
  }
}

resource "aws_s3_bucket_policy" "screens" {
  bucket = aws_s3_bucket.screens.id
  policy = data.aws_iam_policy_document.screens.json

  depends_on = [aws_s3_bucket_public_access_block.screens]
}

# --- CloudFront ---

resource "aws_cloudfront_origin_access_control" "screens" {
  name                              = "${var.name}-screens"
  origin_access_control_origin_type = "s3"
  signing_behavior                  = "always"
  signing_protocol                  = "sigv4"
}

# 배포에 붙어 있는 VPC 오리진은 고칠 수 없다 → ALB 가 바뀌면 고치지 않고 새로 만든다
resource "terraform_data" "alb_arn" {
  input = data.aws_lb.edge.arn
}

# 프라이빗 ALB 로 가는 길. 클러스터를 새로 만들어 ALB 가 바뀌면 새 오리진을 먼저 붙이고 옛것을 지운다
resource "aws_cloudfront_vpc_origin" "alb" {
  vpc_origin_endpoint_config {
    name                   = "${var.name}-${substr(sha1(data.aws_lb.edge.arn), 0, 8)}"
    arn                    = data.aws_lb.edge.arn
    http_port              = 80
    https_port             = 443
    origin_protocol_policy = "https-only"

    origin_ssl_protocols {
      items    = ["TLSv1.2"]
      quantity = 1
    }
  }

  lifecycle {
    create_before_destroy = true
    replace_triggered_by  = [terraform_data.alb_arn]
  }
}

data "aws_cloudfront_cache_policy" "disabled" {
  name = "Managed-CachingDisabled"
}

# Host·쿠키·쿼리·헤더를 그대로 ALB 로 (ALB 가 Host 로 나누고, BFF 세션 쿠키가 간다)
data "aws_cloudfront_origin_request_policy" "all_viewer" {
  name = "Managed-AllViewer"
}

# S3 객체의 Cache-Control 을 따른다(index.html no-cache, assets/ 1년) → 새 화면을 올려도 캐시 무효화가 필요 없다
resource "aws_cloudfront_cache_policy" "screens" {
  name        = "${var.name}-screens"
  min_ttl     = 0
  default_ttl = 0
  max_ttl     = 31536000

  parameters_in_cache_key_and_forwarded_to_origin {
    enable_accept_encoding_gzip   = true
    enable_accept_encoding_brotli = true
    cookies_config {
      cookie_behavior = "none"
    }
    headers_config {
      header_behavior = "none"
    }
    query_strings_config {
      query_string_behavior = "none"
    }
  }
}

resource "aws_cloudfront_function" "spa" {
  name    = "${var.name}-spa-index"
  runtime = "cloudfront-js-2.0"
  comment = "Host -> screen folder, paths without a file extension -> index.html"
  publish = true
  code    = "var FOLDERS = ${jsonencode(local.screen_folders)};\n${file("${local.functions}/spa-index.js")}"
}

resource "aws_cloudfront_function" "strip_forwarded" {
  name    = "${var.name}-strip-forwarded"
  runtime = "cloudfront-js-2.0"
  comment = "Drop viewer X-Forwarded-Host and X-Forwarded-Prefix before the ALB"
  publish = true
  code    = file("${local.functions}/strip-forwarded.js")
}

resource "aws_cloudfront_distribution" "this" {
  enabled         = true
  comment         = var.name
  aliases         = keys(local.screen_folders)
  http_version    = "http2and3"
  is_ipv6_enabled = true
  # 한국·일본 등 아시아 포함
  price_class = "PriceClass_200"

  origin {
    origin_id   = "alb"
    domain_name = data.aws_lb.edge.dns_name

    vpc_origin_config {
      vpc_origin_id = aws_cloudfront_vpc_origin.alb.id
    }
  }

  origin {
    origin_id                = "s3"
    domain_name              = aws_s3_bucket.screens.bucket_regional_domain_name
    origin_access_control_id = aws_cloudfront_origin_access_control.screens.id
  }

  default_cache_behavior {
    target_origin_id       = "s3"
    viewer_protocol_policy = "redirect-to-https"
    allowed_methods        = ["GET", "HEAD", "OPTIONS"]
    cached_methods         = ["GET", "HEAD"]
    cache_policy_id        = aws_cloudfront_cache_policy.screens.id
    compress               = true

    function_association {
      event_type   = "viewer-request"
      function_arn = aws_cloudfront_function.spa.arn
    }
  }

  dynamic "ordered_cache_behavior" {
    for_each = distinct(concat(local.scg_paths, local.sas_paths))
    content {
      path_pattern             = ordered_cache_behavior.value
      target_origin_id         = "alb"
      viewer_protocol_policy   = "redirect-to-https"
      allowed_methods          = ["GET", "HEAD", "OPTIONS", "PUT", "POST", "PATCH", "DELETE"]
      cached_methods           = ["GET", "HEAD"]
      cache_policy_id          = data.aws_cloudfront_cache_policy.disabled.id
      origin_request_policy_id = data.aws_cloudfront_origin_request_policy.all_viewer.id
      compress                 = true

      function_association {
        event_type   = "viewer-request"
        function_arn = aws_cloudfront_function.strip_forwarded.arn
      }
    }
  }

  viewer_certificate {
    acm_certificate_arn      = data.aws_acm_certificate.cloudfront.arn
    ssl_support_method       = "sni-only"
    minimum_protocol_version = "TLSv1.2_2021"
  }

  restrictions {
    geo_restriction {
      restriction_type = "none"
    }
  }
}
