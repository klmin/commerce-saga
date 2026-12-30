# 이메일 인증·소셜 로그인 사이트 설정 (ADR 0044). payment.tftest.hcl 과 같은 mock 공급자로 돈다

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

run "off_by_default" {
  command = apply

  assert {
    condition     = contains(split("\n", aws_ssm_parameter.site_env.value), "EMAIL_VERIFICATION=false") && !can(regex("(?m)^(MAIL_|AUTH_)", aws_ssm_parameter.site_env.value))
    error_message = "기본은 이메일 인증·메일·소셜 로그인 설정이 없다"
  }
  assert {
    condition     = length(aws_iam_role_policy.app_mail) == 0 && length(aws_iam_role_policy.app_social_secrets) == 0 && length(output.social_secret_params) == 0
    error_message = "끄면 메일·시크릿 권한도 없다"
  }
}

run "mail_only" {
  command = apply

  variables {
    email_verification = true
  }

  assert {
    condition = alltrue([for line in ["EMAIL_VERIFICATION=true", "MAIL_SENDER=ses", "MAIL_SES_REGION=ap-northeast-2", "MAIL_FROM=no-reply@klmin.dev"] :
    contains(split("\n", aws_ssm_parameter.site_env.value), line)])
    error_message = "사이트 설정에 SES 와 보내는 주소"
  }
  assert {
    condition = (
      toset(data.aws_iam_policy_document.app_mail[0].statement[0].actions) == toset(["ses:SendEmail"])
      && toset(data.aws_iam_policy_document.app_mail[0].statement[0].resources) == toset(["arn:aws:ses:ap-northeast-2:123456789012:identity/klmin.dev"])
      && one(data.aws_iam_policy_document.app_mail[0].statement[0].condition).variable == "ses:FromAddress"
      && toset(one(data.aws_iam_policy_document.app_mail[0].statement[0].condition).values) == toset(["no-reply@klmin.dev"])
    )
    error_message = "보내는 도메인·주소 하나로만 보낼 수 있다"
  }
  assert {
    condition     = length(aws_iam_role_policy.app_social_secrets) == 0
    error_message = "소셜 회사가 없으면 시크릿 권한도 없다"
  }
}

run "mail_smtp" {
  command = apply

  variables {
    email_verification = true
    mail_smtp          = { host = "smtp.resend.com", username = "resend" }
  }

  assert {
    condition = alltrue([for line in [
      "EMAIL_VERIFICATION=true", "MAIL_SENDER=smtp", "MAIL_FROM=no-reply@klmin.dev",
      "MAIL_SMTP_HOST=smtp.resend.com", "MAIL_SMTP_PORT=587", "MAIL_SMTP_USERNAME=resend",
      "MAIL_SMTP_PASSWORD_PARAM=/commerce-saga/ec2/smtp-password",
    ] : contains(split("\n", aws_ssm_parameter.site_env.value), line)])
    error_message = "사이트 설정에 SMTP 서비스와 비밀번호 파라미터 이름"
  }
  assert {
    condition     = !strcontains(aws_ssm_parameter.site_env.value, "MAIL_SES") && !strcontains(aws_ssm_parameter.site_env.value, "SMTP_PASSWORD=")
    error_message = "SES 설정과 비밀번호 값은 없다"
  }
  assert {
    condition = (
      length(data.aws_iam_policy_document.app_mail[0].statement) == 1
      && toset(data.aws_iam_policy_document.app_mail[0].statement[0].actions) == toset(["ssm:GetParameter"])
      && toset(data.aws_iam_policy_document.app_mail[0].statement[0].resources) == toset(["arn:aws:ssm:ap-northeast-2:123456789012:parameter/commerce-saga/ec2/smtp-password"])
    )
    error_message = "SES 권한 없이 비밀번호 파라미터만 읽는다"
  }
}

run "smtp_without_verification" {
  command = plan

  variables {
    mail_smtp = { host = "smtp.resend.com", username = "resend" }
  }

  expect_failures = [var.mail_smtp]
}

run "social" {
  command = apply

  variables {
    email_verification = true
    social_providers = {
      google = { client_id = "123-abc.apps.googleusercontent.com" }
      kakao  = { client_id = "kakao1", scopes = "openid" }
    }
  }

  assert {
    condition = alltrue([for line in [
      "AUTH_GOOGLE_CLIENT_ID=123-abc.apps.googleusercontent.com",
      "AUTH_GOOGLE_CLIENT_SECRET_PARAM=/commerce-saga/ec2/google-client-secret",
      "AUTH_KAKAO_CLIENT_ID=kakao1",
      "AUTH_KAKAO_CLIENT_SECRET_PARAM=/commerce-saga/ec2/kakao-client-secret",
      "AUTH_KAKAO_SCOPES=openid",
    ] : contains(split("\n", aws_ssm_parameter.site_env.value), line)])
    error_message = "사이트 설정에 client-id 와 시크릿 파라미터 이름"
  }
  assert {
    condition     = !strcontains(aws_ssm_parameter.site_env.value, "NAVER") && !strcontains(aws_ssm_parameter.site_env.value, "CLIENT_SECRET=")
    error_message = "켜지 않은 회사와 시크릿 값은 없다"
  }
  assert {
    condition = toset(data.aws_iam_policy_document.app_social_secrets[0].statement[0].resources) == toset([
      "arn:aws:ssm:ap-northeast-2:123456789012:parameter/commerce-saga/ec2/google-client-secret",
      "arn:aws:ssm:ap-northeast-2:123456789012:parameter/commerce-saga/ec2/kakao-client-secret",
    ])
    error_message = "켠 회사의 파라미터만 읽는다"
  }
}

run "social_without_mail" {
  command = plan

  variables {
    social_providers = { google = { client_id = "a" } }
  }

  expect_failures = [var.social_providers]
}

run "unknown_provider" {
  command = plan

  variables {
    email_verification = true
    social_providers   = { facebook = { client_id = "a" } }
  }

  expect_failures = [var.social_providers]
}

run "scopes_only_for_kakao" {
  command = plan

  variables {
    email_verification = true
    social_providers   = { google = { client_id = "a", scopes = "openid" } }
  }

  expect_failures = [var.social_providers]
}

run "bootstrap_admin_off" {
  command = apply

  assert {
    condition     = length(aws_iam_role_policy.app_bootstrap_admin) == 0 && !strcontains(aws_ssm_parameter.site_env.value, "BOOTSTRAP_ADMIN")
    error_message = "켜지 않으면 권한도 사이트 설정도 없다"
  }
}

run "bootstrap_admin_on" {
  command = apply

  variables {
    bootstrap_admin = true
  }

  assert {
    condition = (contains(split("\n", aws_ssm_parameter.site_env.value), "BOOTSTRAP_ADMIN_PASSWORD_PARAM=/commerce-saga/ec2/bootstrap-admin-password")
    && output.bootstrap_admin_password_param == "/commerce-saga/ec2/bootstrap-admin-password")
    error_message = "사이트 설정에는 파라미터 이름만"
  }
  assert {
    condition = (one(data.aws_iam_policy_document.app_bootstrap_admin[0].statement[0].resources)
    == "arn:aws:ssm:ap-northeast-2:123456789012:parameter/commerce-saga/ec2/bootstrap-admin-password")
    error_message = "역할은 그 파라미터 하나만 읽는다"
  }
}
