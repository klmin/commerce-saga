# CloudFront·S3·ALB 규칙·잠금 설정 조합을 확인한다 (ADR 0039·0042). AWS 계정 없이 mock 공급자로 돈다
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
  domain                      = "shop.example.com"
  admin_domain                = "Admin.Example.com"
  auth_domain                 = "auth.example.com"
  certificate_arn             = "arn:aws:acm:ap-northeast-2:123456789012:certificate/alb"
  cloudfront_certificate_arn  = "arn:aws:acm:us-east-1:123456789012:certificate/cf"
  screens_on_s3               = true
  alb_cloudfront_only         = true
}

run "edge" {
  # 원본 목록(S3 버킷 주소)은 apply 뒤에 알려진다. mock 공급자라 실제로 만들지 않는다
  command = apply

  assert {
    condition     = length(aws_cloudfront_distribution.screens) == 1 && aws_cloudfront_distribution.screens[0].aliases == toset(["shop.example.com", "admin.example.com", "auth.example.com"])
    error_message = "배포 하나에 도메인 셋 (소문자로)"
  }
  assert {
    condition     = one(aws_cloudfront_distribution.screens[0].default_cache_behavior).target_origin_id == "s3" && one(one(aws_cloudfront_distribution.screens[0].default_cache_behavior).function_association).function_arn == aws_cloudfront_function.spa[0].arn
    error_message = "기본은 S3 + Host → 화면 폴더 Function"
  }
  assert {
    condition     = startswith(aws_cloudfront_function.spa[0].code, "var FOLDERS = {\"admin.example.com\":\"admin\",\"auth.example.com\":\"auth\",\"shop.example.com\":\"web\"};\n")
    error_message = "Function 앞에 도메인 → 화면 폴더 표"
  }
  assert {
    condition     = alltrue([for o in aws_cloudfront_distribution.screens[0].origin : o.origin_path == null || o.origin_path == ""])
    error_message = "화면 폴더는 Function 이 붙인다(origin_path 없음)"
  }
  assert {
    condition = length(aws_cloudfront_distribution.screens[0].ordered_cache_behavior) == 15 && alltrue([
      for b in aws_cloudfront_distribution.screens[0].ordered_cache_behavior :
      b.target_origin_id == "alb" && one(b.function_association).function_arn == aws_cloudfront_function.strip_forwarded[0].arn
    ])
    error_message = "서버 경로 = Gateway 경로 ∪ SAS 경로, 모두 ALB + 앞단 헤더 지우기"
  }
  assert {
    condition     = aws_lb_target_group.backend["gateway"].port == 8000 && aws_lb_target_group.backend["auth-service"].port == 8086 && alltrue([for t in aws_lb_target_group.backend : t.health_check[0].path == "/actuator/health/readiness"])
    error_message = "대상 그룹 = Gateway :8000, auth-service :8086, 헬스체크는 readiness"
  }
  assert {
    condition = { for k, a in aws_lb_target_group_attachment.backend : k => a.port } == {
      gateway = 8000, gateway-2 = 8001, auth-service = 8086, auth-service-2 = 8087
    }
    error_message = "서비스마다 대상 둘: 배포가 번갈아 쓰는 포트를 늘 등록해 둔다 (ADR 0046)"
  }
  assert {
    condition     = aws_lb_listener.https.default_action[0].type == "fixed-response" && aws_lb_listener.https.default_action[0].fixed_response[0].status_code == "403"
    error_message = "규칙에 맞지 않으면 403"
  }
  assert {
    # Host 2 + 비밀 헤더 1 → 경로 2개씩 2규칙, Host 1 + 헤더 1 → 경로 3개씩 3규칙
    condition     = length(aws_lb_listener_rule.backend) == 6 && alltrue([for r in aws_lb_listener_rule.backend : length(r.condition) == 3])
    error_message = "규칙 다섯 개, 모두 Host·경로·비밀 헤더"
  }
  assert {
    condition = alltrue([
      for r in aws_lb_listener_rule.backend :
      sum([for c in r.condition : length(flatten([c.host_header[*].values, c.path_pattern[*].values, c.http_header[*].values]))]) <= 5
    ])
    error_message = "규칙 하나의 조건 값은 5개까지"
  }
  assert {
    condition = (
      toset(flatten([for k, r in aws_lb_listener_rule.backend : [for c in r.condition : c.path_pattern[*].values] if startswith(k, "gateway-")])) == toset(local.scg_paths) &&
      toset(flatten([for k, r in aws_lb_listener_rule.backend : [for c in r.condition : c.host_header[*].values] if startswith(k, "gateway-")])) == toset(["shop.example.com", "admin.example.com"]) &&
      toset(flatten([for k, r in aws_lb_listener_rule.backend : [for c in r.condition : c.path_pattern[*].values] if startswith(k, "auth-service-")])) == toset(local.sas_paths) &&
      toset(flatten([for k, r in aws_lb_listener_rule.backend : [for c in r.condition : c.host_header[*].values] if startswith(k, "auth-service-")])) == toset(["auth.example.com"])
    )
    error_message = "화면 도메인의 SCG 경로 → gateway, 인증 도메인의 SAS 경로 → auth-service (Caddyfile.host 와 같게)"
  }
  assert {
    condition     = length(aws_vpc_security_group_ingress_rule.alb_https_cloudfront) == 1 && length(aws_lb.this.security_groups) == 1
    error_message = "ALB 는 CloudFront 접두사 목록만 443"
  }
  assert {
    condition = alltrue([
      for rules in [aws_vpc_security_group_ingress_rule.app_from_alb, aws_vpc_security_group_egress_rule.alb_to_app] :
      toset([for r in rules : r.from_port]) == toset([8000, 8001, 8086, 8087]) && alltrue([for r in rules : r.from_port == r.to_port])
    ])
    error_message = "ALB → EC2 는 8000·8001·8086·8087 만 (80 없음)"
  }
  assert {
    condition     = strcontains(aws_ssm_parameter.site_env.value, "CDN_TRUSTED_PROXIES=130.176.0.0/18,3.172.0.0/18\n") && !strcontains(aws_ssm_parameter.site_env.value, "CADDY")
    error_message = "CloudFront 원본 주소를 Gateway·auth-service 가 믿는다(실제 사용자 IP). Caddy 설정은 없다"
  }
  assert {
    condition     = length(aws_iam_role_policy.deploy_screens) == 1
    error_message = "배포 역할이 화면 버킷에 올릴 수 있다"
  }
}

# EC2 는 도메인 셋 + CloudFront + 화면 S3 + ALB 잠금이 모두 있어야 plan 이 된다 (ADR 0042 5절)
run "needs_domains" {
  command = plan

  variables {
    domain       = ""
    admin_domain = ""
    auth_domain  = ""
  }

  expect_failures = [aws_lb_target_group.backend]
}

run "needs_cloudfront" {
  command = plan

  variables {
    cloudfront_certificate_arn = ""
  }

  expect_failures = [aws_lb_target_group.backend]
}

run "needs_screens_on_s3" {
  command = plan

  variables {
    screens_on_s3 = false
  }

  expect_failures = [aws_lb_target_group.backend]
}

run "needs_alb_lock" {
  command = plan

  variables {
    alb_cloudfront_only = false
  }

  expect_failures = [aws_lb_target_group.backend]
}

run "cloudfront_cert_must_be_us_east_1" {
  command = plan

  variables {
    cloudfront_certificate_arn = "arn:aws:acm:ap-northeast-2:123456789012:certificate/cf"
  }

  expect_failures = [var.cloudfront_certificate_arn]
}
