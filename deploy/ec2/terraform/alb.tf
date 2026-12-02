# ALB (public 서브넷 2개) → 대상 그룹 → EC2:80 (Caddy). Caddy 가 경로로 화면·Gateway·SAS 에 나눈다
# 인증서가 있으면 TLS 는 ALB 에서 끝내고, Caddy 에는 http + X-Forwarded-Proto: https 로 넘긴다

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

  # Caddy → 사용자 화면(web). 첫 배포 전에는 unhealthy(502)가 정상
  health_check {
    path                = "/"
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

  default_action {
    type             = "forward"
    target_group_arn = aws_lb_target_group.app.arn
  }
}
