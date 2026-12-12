# ALB (public 서브넷 2개) → 대상 그룹 → EC2:80 (Caddy). Caddy 가 Host(호스트 방식)·경로(경로 방식)로 화면·Gateway·SAS 에 나눈다
# 인증서가 있으면 TLS 는 ALB 에서 끝내고, Caddy 에는 http + X-Forwarded-Proto: https 로 넘긴다
# alb_cloudfront_only 이면 우리 CloudFront 가 붙인 비밀 헤더가 있는 요청만 전달하고 나머지는 403 (ADR 0039)

locals {
  alb_locked = var.alb_cloudfront_only && local.cdn
}

resource "aws_lb" "this" {
  name               = var.name
  load_balancer_type = "application"
  internal           = false
  security_groups    = [aws_security_group.alb.id]
  subnets            = aws_subnet.public[*].id

  drop_invalid_header_fields = true
}

resource "aws_lb_target_group" "app" {
  name     = "${var.name}-app"
  port     = 80
  protocol = "HTTP"
  vpc_id   = aws_vpc.this.id

  # 빠지는 대상의 처리 중 요청을 기다리는 시간 (인스턴스 하나라 교체할 때만 의미 있다)
  deregistration_delay = 30

  # Caddy 가 직접 200 을 낸다(Caddyfile 의 /healthz). 화면을 S3 로 옮겨도 서버를 본다. 첫 배포 전에는 unhealthy(502)가 정상
  health_check {
    path                = "/healthz"
    matcher             = "200-399"
    interval            = 15
    timeout             = 5
    healthy_threshold   = 2
    unhealthy_threshold = 3
  }
}

resource "aws_lb_target_group_attachment" "app" {
  target_group_arn = aws_lb_target_group.app.arn
  target_id        = aws_instance.app.id
  port             = 80
}

# 인증서가 없으면 80 에서 바로 전달
resource "aws_lb_listener" "http_forward" {
  count = var.certificate_arn == "" ? 1 : 0

  load_balancer_arn = aws_lb.this.arn
  port              = 80
  protocol          = "HTTP"

  default_action {
    type             = "forward"
    target_group_arn = aws_lb_target_group.app.arn
  }
}

# 인증서가 있으면 80 → 443 으로 돌리고 443 에서 전달
resource "aws_lb_listener" "http_redirect" {
  count = var.certificate_arn == "" ? 0 : 1

  load_balancer_arn = aws_lb.this.arn
  port              = 80
  protocol          = "HTTP"

  default_action {
    type = "redirect"
    redirect {
      protocol    = "HTTPS"
      port        = "443"
      status_code = "HTTP_301"
    }
  }
}

resource "aws_lb_listener" "https" {
  count = var.certificate_arn == "" ? 0 : 1

  load_balancer_arn = aws_lb.this.arn
  port              = 443
  protocol          = "HTTPS"
  ssl_policy        = "ELBSecurityPolicy-TLS13-1-2-2021-06"
  certificate_arn   = var.certificate_arn

  # 잠그면 기본은 403, 비밀 헤더가 맞는 요청만 아래 규칙이 전달한다
  dynamic "default_action" {
    for_each = local.alb_locked ? [] : [1]
    content {
      type             = "forward"
      target_group_arn = aws_lb_target_group.app.arn
    }
  }

  dynamic "default_action" {
    for_each = local.alb_locked ? [1] : []
    content {
      type = "fixed-response"
      fixed_response {
        content_type = "text/plain"
        message_body = "Forbidden"
        status_code  = "403"
      }
    }
  }
}

resource "aws_lb_listener_rule" "from_cloudfront" {
  count = local.alb_locked ? 1 : 0

  listener_arn = aws_lb_listener.https[0].arn
  priority     = 1

  condition {
    http_header {
      http_header_name = local.origin_verify_header
      values           = [random_password.origin_verify[0].result]
    }
  }

  action {
    type             = "forward"
    target_group_arn = aws_lb_target_group.app.arn
  }
}

check "alb_cloudfront_only_needs_cdn" {
  assert {
    condition     = !var.alb_cloudfront_only || local.cdn
    error_message = "alb_cloudfront_only 는 CloudFront 를 만들 때(도메인 셋 + certificate_arn + cloudfront_certificate_arn)만 켤 수 있다."
  }
}
