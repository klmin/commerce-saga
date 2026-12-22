# 결제 PG 사이트 설정 (ADR 0043). observability.tftest.hcl 과 같은 mock 공급자로 돈다

mock_provider "aws" {
  mock_data "aws_caller_identity" {
    defaults = { account_id = "123456789012" }
  }
  mock_data "aws_ssm_parameter" {
    defaults = { insecure_value = "ami-12345678" }
  }
  mock_data "aws_iam_policy_document" {
    defaults = { json = "{}" }
  }
  mock_data "aws_ec2_managed_prefix_list" {
    defaults = { entries = [{ cidr = "130.176.0.0/18", description = "" }] }
  }
  mock_resource "aws_lb" {
    defaults = { arn = "arn:aws:elasticloadbalancing:ap-northeast-2:123456789012:loadbalancer/app/test/1", dns_name = "test-1.ap-northeast-2.elb.amazonaws.com" }
  }
  mock_resource "aws_lb_target_group" {
    defaults = { arn = "arn:aws:elasticloadbalancing:ap-northeast-2:123456789012:targetgroup/test/1" }
  }
  mock_resource "aws_lb_listener" {
    defaults = { arn = "arn:aws:elasticloadbalancing:ap-northeast-2:123456789012:listener/app/test/1/1" }
  }
  mock_resource "aws_cloudfront_function" {
    defaults = { arn = "arn:aws:cloudfront::123456789012:function/test" }
  }
}

mock_provider "random" {}

# EC2 는 도메인 셋 + CloudFront + 화면 S3 + ALB 잠금이 필수다(alb.tf precondition, ADR 0042)
variables {
  create_github_oidc_provider = true
  domain                      = "shop.example.com"
  admin_domain                = "admin.example.com"
  auth_domain                 = "auth.example.com"
  certificate_arn             = "arn:aws:acm:ap-northeast-2:123456789012:certificate/alb"
  cloudfront_certificate_arn  = "arn:aws:acm:us-east-1:123456789012:certificate/cf"
  screens_on_s3               = true
  alb_cloudfront_only         = true
}

run "fake_by_default" {
  command = apply

  assert {
    condition     = contains(split("\n", aws_ssm_parameter.site_env.value), "PAYMENT_GATEWAY=fake") && !strcontains(aws_ssm_parameter.site_env.value, "TOSS_")
    error_message = "기본은 가짜 PG, 토스 설정 없음"
  }
  assert {
    condition     = length(aws_iam_role_policy.app_toss_secret) == 0 && output.toss_secret_key_param == null
    error_message = "가짜 PG 면 비밀 키 권한도 파라미터도 없다"
  }
}

run "toss" {
  command = apply

  variables {
    payment_gateway = "toss"
    toss_client_key = "test_gck_docs_Ovk5rk1EwkEbP0W43n07xlzm"
  }

  assert {
    condition = alltrue([for line in [
      "PAYMENT_GATEWAY=toss",
      "TOSS_CLIENT_KEY=test_gck_docs_Ovk5rk1EwkEbP0W43n07xlzm",
      "TOSS_SECRET_KEY_PARAM=/commerce-saga/ec2/toss-secret-key",
    ] : contains(split("\n", aws_ssm_parameter.site_env.value), line)])
    error_message = "사이트 설정에 PG·클라이언트 키·비밀 키 파라미터 이름"
  }
  assert {
    condition     = !strcontains(aws_ssm_parameter.site_env.value, "TOSS_SECRET_KEY=")
    error_message = "비밀 키 값은 사이트 설정(String)에 넣지 않는다"
  }
  assert {
    condition = (
      length(aws_iam_role_policy.app_toss_secret) == 1
      && toset(data.aws_iam_policy_document.app_toss_secret[0].statement[0].resources) == toset(["arn:aws:ssm:ap-northeast-2:123456789012:parameter/commerce-saga/ec2/toss-secret-key"])
    )
    error_message = "인스턴스 역할은 그 파라미터 하나만 읽는다"
  }
  assert {
    condition     = output.toss_secret_key_param == "/commerce-saga/ec2/toss-secret-key"
    error_message = "넣을 파라미터 이름을 알려 준다"
  }
}

run "toss_without_client_key" {
  command = plan

  variables {
    payment_gateway = "toss"
  }

  expect_failures = [var.toss_client_key]
}

run "toss_live_client_key" {
  command = plan

  variables {
    payment_gateway = "toss"
    toss_client_key = "live_gck_abc"
  }

  expect_failures = [var.toss_client_key]
}

run "unknown_gateway" {
  command = plan

  variables {
    payment_gateway = "inicis"
  }

  expect_failures = [var.payment_gateway]
}

# API 개별 연동 키(결제창, 사업자 없이 받는 테스트 키)도 받는다
run "toss_api_individual_key" {
  command = plan

  variables {
    payment_gateway = "toss"
    toss_client_key = "test_ck_abc"
  }

  assert {
    condition     = contains(split("\n", aws_ssm_parameter.site_env.value), "TOSS_CLIENT_KEY=test_ck_abc")
    error_message = "API 개별 연동 테스트 키가 사이트 설정에 들어가야 한다"
  }
}

run "toss_api_individual_live_key" {
  command = plan

  variables {
    payment_gateway = "toss"
    toss_client_key = "live_ck_abc"
  }

  expect_failures = [var.toss_client_key]
}
