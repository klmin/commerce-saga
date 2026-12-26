# 관측성 사이트 설정: Loki·Tempo S3 저장 (ADR 0040), 경보 문턱값 프로필 (ADR 0013). AWS 계정 없이 mock 공급자로 돈다(cdn.tftest.hcl 과 같다). 사이트 설정은 ALB 주소에 달려 apply(mock)로 본다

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
  # 이미 있는 버킷 (EC2 와 다른 리전이어도 버킷의 리전을 쓴다)
  mock_data "aws_s3_bucket" {
    defaults = { arn = "arn:aws:s3:::tfd-dev", bucket_region = "us-west-2" }
  }
  mock_data "aws_ec2_managed_prefix_list" {
    defaults = { entries = [{ cidr = "130.176.0.0/18", description = "" }, { cidr = "3.172.0.0/18", description = "" }] }
  }
  # 공급자가 ARN 형식을 검사하는 곳만 그럴듯한 값을 준다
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

# EC2 가 성립하는 최소 조합 (ADR 0042: 도메인 셋 + CloudFront + 화면 S3 + ALB 잠금)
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

run "no_bucket_disk" {
  command = apply

  assert {
    condition     = length(aws_iam_role_policy.app_observability) == 0 && !strcontains(aws_ssm_parameter.site_env.value, "OBS_")
    error_message = "버킷이 없으면 권한도 사이트 설정도 없다 (서버 디스크)"
  }
}

run "existing_bucket" {
  command = apply

  variables {
    observability_bucket = "tfd-dev"
  }

  assert {
    condition = alltrue([for line in [
      "OBS_BUCKET=tfd-dev",
      "OBS_S3_REGION=us-west-2",
      "OBS_S3_ENDPOINT=s3.us-west-2.amazonaws.com",
      "OBS_S3_INSECURE=false",
    ] : contains(split("\n", aws_ssm_parameter.site_env.value), line)])
    error_message = "사이트 설정에 버킷·버킷의 리전·AWS 주소가 들어간다"
  }
  assert {
    condition     = !strcontains(aws_ssm_parameter.site_env.value, "OBS_S3_ACCESS_KEY") && !strcontains(aws_ssm_parameter.site_env.value, "OBS_S3_SECRET_KEY")
    error_message = "키는 넣지 않는다 (인스턴스 역할)"
  }
  assert {
    condition     = length(aws_iam_role_policy.app_observability) == 1
    error_message = "인스턴스 역할에 버킷 권한"
  }
  assert {
    condition     = toset(data.aws_iam_policy_document.app_observability[0].statement[0].resources) == toset(["arn:aws:s3:::tfd-dev/loki/*", "arn:aws:s3:::tfd-dev/tempo/*"])
    error_message = "객체 권한은 loki/·tempo/ 아래만"
  }
  assert {
    condition = (
      data.aws_iam_policy_document.app_observability[0].statement[1].resources == toset(["arn:aws:s3:::tfd-dev"])
      && length(data.aws_iam_policy_document.app_observability[0].statement[1].condition) == 0
    )
    error_message = "목록은 그 버킷 하나에 조건 없이 (조건을 걸면 없는 객체가 404 가 아니라 403)"
  }
}

run "alert_profile_prod_by_default" {
  command = apply

  assert {
    condition     = contains(split("\n", aws_ssm_parameter.site_env.value), "ALERT_PROFILE=prod")
    error_message = "EC2 는 기본으로 운영 문턱값"
  }
}

run "alert_profile_demo" {
  command = apply

  variables {
    alert_profile = "demo"
  }

  assert {
    condition     = contains(split("\n", aws_ssm_parameter.site_env.value), "ALERT_PROFILE=demo")
    error_message = "시연용 짧은 문턱값도 고를 수 있다"
  }
}

run "alert_profile_unknown" {
  command = plan

  variables {
    alert_profile = "staging"
  }

  expect_failures = [var.alert_profile]
}

run "alert_overrides" {
  command = apply

  variables {
    alert_overrides = { ALERT_CONSUMER_LAG = "5000", ALERT_SLOT_LAG_MIB = "4096" }
  }

  assert {
    condition = alltrue([for line in ["ALERT_PROFILE=prod", "ALERT_CONSUMER_LAG=5000", "ALERT_SLOT_LAG_MIB=4096"] :
    contains(split("\n", aws_ssm_parameter.site_env.value), line)])
    error_message = "프로필은 그대로, 준 값만 사이트 설정에"
  }
}

run "alert_overrides_unknown_name" {
  command = plan

  variables {
    alert_overrides = { ALERT_CONSUMER_LAGG = "5000" }
  }

  expect_failures = [var.alert_overrides]
}

run "alert_overrides_not_a_number" {
  command = plan

  variables {
    alert_overrides = { ALERT_CONSUMER_LAG = "1 or vector(1)" }
  }

  expect_failures = [var.alert_overrides]
}

run "discord_alerts_off" {
  command = apply

  assert {
    condition     = length(aws_iam_role_policy.app_discord_webhook) == 0 && !strcontains(aws_ssm_parameter.site_env.value, "DISCORD")
    error_message = "켜지 않으면 권한도 사이트 설정도 없다"
  }
}

run "discord_alerts_on" {
  command = apply

  variables {
    discord_alerts = true
  }

  assert {
    condition = (contains(split("\n", aws_ssm_parameter.site_env.value), "DISCORD_WEBHOOK_PARAM=/commerce-saga/ec2/discord-webhook-url")
    && output.discord_webhook_param == "/commerce-saga/ec2/discord-webhook-url")
    error_message = "사이트 설정에는 파라미터 이름만"
  }
  assert {
    condition = (one(data.aws_iam_policy_document.app_discord_webhook[0].statement[0].resources)
    == "arn:aws:ssm:ap-northeast-2:123456789012:parameter/commerce-saga/ec2/discord-webhook-url")
    error_message = "역할은 그 파라미터 하나만 읽는다"
  }
}
