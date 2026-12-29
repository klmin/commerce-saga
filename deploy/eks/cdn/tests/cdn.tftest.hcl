# AWS 계정 없이 plan 만 본다 (mock 공급자)
mock_provider "aws" {
  mock_data "aws_iam_policy_document" {
    defaults = { json = "{}" }
  }
  mock_data "aws_lb" {
    defaults = {
      arn      = "arn:aws:elasticloadbalancing:ap-northeast-2:000000000000:loadbalancer/app/orderly-eks/0123456789abcdef"
      dns_name = "internal-orderly-eks.ap-northeast-2.elb.amazonaws.com"
    }
  }
}

mock_provider "aws" {
  alias = "us_east_1"
  mock_data "aws_acm_certificate" {
    defaults = { arn = "arn:aws:acm:us-east-1:000000000000:certificate/ci" }
  }
}

variables {
  account_id = "000000000000"
}

run "screens_from_s3_and_api_from_private_alb" {
  command = plan

  assert {
    condition     = aws_cloudfront_distribution.this.default_cache_behavior[0].target_origin_id == "s3"
    error_message = "화면은 S3 에서 낸다"
  }

  assert {
    condition = alltrue([for b in aws_cloudfront_distribution.this.ordered_cache_behavior :
    b.target_origin_id == "alb" && length(b.function_association) == 1])
    error_message = "서버 경로는 모두 ALB 로 가고 앞단 헤더를 지운다"
  }

  assert {
    condition     = aws_cloudfront_vpc_origin.alb.vpc_origin_endpoint_config[0].origin_protocol_policy == "https-only"
    error_message = "ALB 로는 HTTPS 로만 간다 (X-Forwarded-Proto 가 https 여야 한다)"
  }

  assert {
    condition     = aws_cloudfront_distribution.this.aliases == toset(["app-eks.klmin.dev", "admin-eks.klmin.dev", "auth-eks.klmin.dev"])
    error_message = "배포 하나가 세 도메인을 받는다"
  }
}

run "rejects_wrong_account_id" {
  command = plan
  variables { account_id = "123" }
  expect_failures = [var.account_id]
}
