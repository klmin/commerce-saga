# ALB (public 서브넷 2개) → Host + 경로로 EC2 의 Gateway(:8000·8001)·auth-service(:8086·8087)에 바로 (ADR 0042, Caddy 없음)
# CloudFront 가 443 으로만 붙는다(보안 그룹). TLS 는 ALB 에서 끝내고 앱에는 http + X-Forwarded-Proto: https 로 넘긴다.
# 우리 CloudFront 가 붙인 비밀 헤더가 있는 요청만 규칙이 전달하고 나머지는 403 (ADR 0039). 잠금은 필수다(아래 precondition)

locals {
  alb_locked = var.alb_cloudfront_only && local.cdn

  # 대상 그룹: 이름 → EC2 포트 둘. 배포가 두 포트를 번갈아 쓰므로 하나는 늘 비어 있다(unhealthy 가 정상, ADR 0046)
  backends = {
    gateway      = [8000, 8001]
    auth-service = [8086, 8087]
  }
  # 대상·보안 그룹 규칙: 포트마다 하나 (gateway, gateway-2, ...)
  backend_ports = merge([
    for name, ports in local.backends : {
      for i, port in ports : (i == 0 ? name : "${name}-${i + 1}") => { backend = name, port = port }
    }
  ]...)

  # 규칙 = Caddyfile.host 의 @scg·@sas. 화면 도메인(app.·admin.)의 SCG 경로 → gateway, 인증 도메인의 SAS 경로 → auth-service.
  # 규칙 하나의 조건 값은 5개까지라(Host·경로·헤더 값을 모두 센다) 남는 자리만큼 경로를 묶어 규칙을 나눈다
  routes = [
    { backend = "gateway", hosts = [lower(var.domain), lower(var.admin_domain)], paths = local.scg_paths },
    { backend = "auth-service", hosts = [lower(var.auth_domain)], paths = local.sas_paths },
  ]
  alb_rules = flatten([
    for r in local.routes : [
      for i, paths in chunklist(r.paths, 5 - length(r.hosts) - (local.alb_locked ? 1 : 0)) :
      { key = "${r.backend}-${i}", backend = r.backend, hosts = r.hosts, paths = paths }
    ]
  ])
}

resource "aws_lb" "this" {
  name               = var.name
  load_balancer_type = "application"
  internal           = false
  security_groups    = [aws_security_group.alb.id]
  subnets            = aws_subnet.public[*].id

  drop_invalid_header_fields = true
}

resource "aws_lb_target_group" "backend" {
  for_each = local.backends

  name     = "${var.name}-${each.key}"
  port     = each.value[0]
  protocol = "HTTP"
  vpc_id   = aws_vpc.this.id

  deregistration_delay = 30

  # 앱의 actuator 를 대상 포트로 직접 본다(ALB → EC2 안쪽만. 밖에서는 규칙에 없는 경로라 닿지 않는다).
  # readiness 만 본다: /actuator/health 는 Redis 가 멈춰도 503 이라 두 대상이 모두 unhealthy 가 되고, 그러면 ALB 가 비어 있는
  # 포트로도 보낸다(ADR 0046). 빨리 넣고 빼도록 5초 간격·2번. 첫 배포 전에는 모두 unhealthy(502)가 정상
  health_check {
    path                = "/actuator/health/readiness"
    matcher             = "200"
    interval            = 5
    timeout             = 4
    healthy_threshold   = 2
    unhealthy_threshold = 2
  }

  # EC2 는 도메인 셋 + CloudFront + 화면 S3 + ALB 잠금일 때만 성립한다(Caddy·화면 컨테이너가 없다, ADR 0042 5절).
  # check 블록은 경고만 내고 apply 를 계속하므로 plan 을 멈추는 precondition 으로 둔다
  lifecycle {
    precondition {
      condition     = local.cdn
      error_message = "EC2 는 domain·admin_domain·auth_domain, certificate_arn, cloudfront_certificate_arn(us-east-1)이 모두 있어야 한다 (ADR 0042)."
    }
    precondition {
      condition     = var.screens_on_s3
      error_message = "EC2 는 화면을 S3 에서 낸다: screens_on_s3 = true (ADR 0042)."
    }
    precondition {
      condition     = var.alb_cloudfront_only
      error_message = "alb_cloudfront_only = true 여야 한다. 앞단 헤더 정리를 CloudFront 가 하므로 ALB 를 직접 부를 수 있으면 위조 헤더가 앱에 닿는다 (ADR 0042 3절)."
    }
  }
}

resource "aws_lb_target_group_attachment" "backend" {
  for_each = local.backend_ports

  target_group_arn = aws_lb_target_group.backend[each.value.backend].arn
  target_id        = aws_instance.app.id
  port             = each.value.port
}

# 기본은 막는다: 잠갔으면 403(CloudFront 를 거치지 않음), 아니면 404(목록에 없는 경로, 예: /actuator)
resource "aws_lb_listener" "https" {
  load_balancer_arn = aws_lb.this.arn
  port              = 443
  protocol          = "HTTPS"
  ssl_policy        = "ELBSecurityPolicy-TLS13-1-2-2021-06"
  certificate_arn   = var.certificate_arn

  default_action {
    type = "fixed-response"
    fixed_response {
      content_type = "text/plain"
      message_body = local.alb_locked ? "Forbidden" : "Not Found"
      status_code  = local.alb_locked ? "403" : "404"
    }
  }
}

resource "aws_lb_listener_rule" "backend" {
  for_each = { for i, r in local.alb_rules : r.key => merge(r, { priority = 10 + i }) }

  listener_arn = aws_lb_listener.https.arn
  priority     = each.value.priority

  condition {
    host_header {
      values = each.value.hosts
    }
  }

  condition {
    path_pattern {
      values = each.value.paths
    }
  }

  dynamic "condition" {
    for_each = local.alb_locked ? [1] : []
    content {
      http_header {
        http_header_name = local.origin_verify_header
        values           = [random_password.origin_verify[0].result]
      }
    }
  }

  action {
    type             = "forward"
    target_group_arn = aws_lb_target_group.backend[each.value.backend].arn
  }
}

# 인증서가 필수가 되어 443 리스너는 하나다 (42-1 까지는 count). 80 리스너는 들어오는 대역이 CloudFront(443)뿐이라 지운다
moved {
  from = aws_lb_listener.https[0]
  to   = aws_lb_listener.https
}
