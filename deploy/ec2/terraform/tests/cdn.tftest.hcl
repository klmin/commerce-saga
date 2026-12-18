# CloudFront·S3·ALB 잠금 설정 조합을 plan 으로 확인한다 (ADR 0039·0042). AWS 계정 없이 mock 공급자로 돈다
#   cd deploy/ec2/terraform && terraform init -backend=false && terraform test (apply 도 mock 이라 아무것도 만들지 않는다)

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

variables {
  create_github_oidc_provider = true
}

run "domain_none_no_cdn" {
  command = plan

  assert {
    condition     = length(aws_cloudfront_distribution.screens) == 0 && length(aws_s3_bucket.screens) == 0
    error_message = "도메인이 없으면 CloudFront·버킷을 만들지 않는다"
  }
  assert {
    condition     = aws_lb_target_group.app.health_check[0].path == "/healthz"
    error_message = "ALB 헬스체크는 Caddy 의 /healthz"
  }
}

run "host_mode_without_cloudfront_cert" {
  command = plan

  variables {
    domain          = "shop.example.com"
    admin_domain    = "admin.example.com"
    auth_domain     = "auth.example.com"
    certificate_arn = "arn:aws:acm:ap-northeast-2:123456789012:certificate/alb"
  }

  assert {
    condition     = length(aws_cloudfront_distribution.screens) == 0
    error_message = "CloudFront 인증서가 없으면 지금처럼 ALB 만"
  }
  assert {
    condition     = strcontains(aws_ssm_parameter.site_env.value, "CDN_TRUSTED_PROXIES=\n")
    error_message = "CloudFront 가 없으면 더 믿는 주소가 없다"
  }
  assert {
    condition     = length(aws_lb_listener_rule.from_cloudfront) == 0 && aws_lb_listener.https[0].default_action[0].type == "forward"
    error_message = "잠그지 않으면 ALB 는 그대로 전달"
  }
}

run "cdn_screens_on_alb" {
  command = plan

  variables {
    domain                     = "shop.example.com"
    admin_domain               = "Admin.Example.com"
    auth_domain                = "auth.example.com"
    certificate_arn            = "arn:aws:acm:ap-northeast-2:123456789012:certificate/alb"
    cloudfront_certificate_arn = "arn:aws:acm:us-east-1:123456789012:certificate/cf"
  }

  assert {
    condition     = length(aws_cloudfront_distribution.screens) == 1
    error_message = "배포 하나"
  }
  assert {
    condition     = aws_cloudfront_distribution.screens[0].aliases == toset(["shop.example.com", "admin.example.com", "auth.example.com"])
    error_message = "도메인 셋을 배포 하나에 (소문자로)"
  }
  assert {
    condition     = one(aws_cloudfront_distribution.screens[0].default_cache_behavior).target_origin_id == "alb"
    error_message = "screens_on_s3 가 false 면 화면은 ALB"
  }
  assert {
    condition     = length(aws_cloudfront_distribution.screens[0].ordered_cache_behavior) == 13 && alltrue([for b in aws_cloudfront_distribution.screens[0].ordered_cache_behavior : b.target_origin_id == "alb"])
    error_message = "서버 경로 = Gateway 4개 ∪ SAS 9개, 모두 ALB"
  }
  assert {
    condition     = startswith(aws_cloudfront_function.spa[0].code, "var FOLDERS = {\"admin.example.com\":\"admin\",\"auth.example.com\":\"auth\",\"shop.example.com\":\"web\"};\n")
    error_message = "Function 앞에 도메인 → 화면 폴더 표"
  }
}

run "cdn_screens_on_s3_locked" {
  # 원본 목록(S3 버킷 주소)은 apply 뒤에 알려진다. mock 공급자라 실제로 만들지 않는다
  command = apply

  variables {
    domain                     = "shop.example.com"
    admin_domain               = "admin.example.com"
    auth_domain                = "auth.example.com"
    certificate_arn            = "arn:aws:acm:ap-northeast-2:123456789012:certificate/alb"
    cloudfront_certificate_arn = "arn:aws:acm:us-east-1:123456789012:certificate/cf"
    screens_on_s3              = true
    alb_cloudfront_only        = true
  }

  assert {
    condition     = one(aws_cloudfront_distribution.screens[0].default_cache_behavior).target_origin_id == "s3"
    error_message = "화면 셋은 S3"
  }
  assert {
    condition     = one(one(aws_cloudfront_distribution.screens[0].default_cache_behavior).function_association).event_type == "viewer-request"
    error_message = "S3 기본 동작에 Host → 폴더 Function"
  }
  assert {
    condition     = alltrue([for o in aws_cloudfront_distribution.screens[0].origin : o.origin_path == null || o.origin_path == ""])
    error_message = "화면 폴더는 Function 이 붙인다(origin_path 없음)"
  }
  assert {
    condition     = aws_lb_listener.https[0].default_action[0].type == "fixed-response" && length(aws_lb_listener_rule.from_cloudfront) == 1
    error_message = "잠그면 기본 403, 비밀 헤더 규칙만 전달"
  }
  assert {
    condition     = length(aws_vpc_security_group_ingress_rule.alb_https) == 0 && length(aws_vpc_security_group_ingress_rule.alb_http) == 0 && length(aws_vpc_security_group_ingress_rule.alb_https_cloudfront) == 1
    error_message = "잠그면 CloudFront 접두사 목록만 443"
  }
  assert {
    condition     = strcontains(aws_ssm_parameter.site_env.value, "CDN_TRUSTED_PROXIES=130.176.0.0/18,3.172.0.0/18\n")
    error_message = "CloudFront 원본 주소를 Gateway·auth-service 가 믿는다(실제 사용자 IP)"
  }
  assert {
    condition     = length(aws_iam_role_policy.deploy_screens) == 1
    error_message = "배포 역할이 화면 버킷에 올릴 수 있다"
  }
}

run "cloudfront_cert_must_be_us_east_1" {
  command = plan

  variables {
    cloudfront_certificate_arn = "arn:aws:acm:ap-northeast-2:123456789012:certificate/cf"
  }

  expect_failures = [var.cloudfront_certificate_arn]
}

run "screens_on_s3_without_cdn_warns" {
  command = plan

  variables {
    screens_on_s3       = true
    alb_cloudfront_only = true
  }

  expect_failures = [check.screens_on_s3_need_cdn, check.alb_cloudfront_only_needs_cdn]
}
