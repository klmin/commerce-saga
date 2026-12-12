# 보안 그룹 체인: 인터넷(잠그면 CloudFront 만) → ALB(80·443) → EC2(80, ALB 보안 그룹에서만). EC2 에 22 는 열지 않는다(접속은 SSM)
# DB·Kafka·관측성 포트는 compose 가 호스트에 열지 않는다(docker-compose.ec2.yml)

resource "aws_security_group" "alb" {
  name        = "${var.name}-alb"
  description = "ALB: internet -> 80/443"
  vpc_id      = aws_vpc.this.id

  tags = { Name = "${var.name}-alb" }
}

# 잠그면(alb_cloudfront_only) alb_ingress_cidrs 대신 CloudFront 원본 대역만 443 으로 받는다 (ADR 0039)
resource "aws_vpc_security_group_ingress_rule" "alb_http" {
  for_each = local.alb_locked ? toset([]) : toset(var.alb_ingress_cidrs)

  security_group_id = aws_security_group.alb.id
  cidr_ipv4         = each.value
  ip_protocol       = "tcp"
  from_port         = 80
  to_port           = 80
}

resource "aws_vpc_security_group_ingress_rule" "alb_https" {
  for_each = var.certificate_arn == "" || local.alb_locked ? toset([]) : toset(var.alb_ingress_cidrs)

  security_group_id = aws_security_group.alb.id
  cidr_ipv4         = each.value
  ip_protocol       = "tcp"
  from_port         = 443
  to_port           = 443
}

# CloudFront 가 원본(ALB)에 붙을 때 쓰는 주소들 (AWS 관리형 접두사 목록). 보안 그룹 규칙 한도를 많이 쓴다(약 55개로 센다).
# 잠글 때 보안 그룹에, CloudFront 를 쓰면 늘 Gateway·auth-service 의 믿는 프록시에(compute.tf CDN_TRUSTED_PROXIES)
data "aws_ec2_managed_prefix_list" "cloudfront" {
  count = local.cdn ? 1 : 0

  name = "com.amazonaws.global.cloudfront.origin-facing"
}

resource "aws_vpc_security_group_ingress_rule" "alb_https_cloudfront" {
  count = local.alb_locked ? 1 : 0

  security_group_id = aws_security_group.alb.id
  prefix_list_id    = data.aws_ec2_managed_prefix_list.cloudfront[0].id
  ip_protocol       = "tcp"
  from_port         = 443
  to_port           = 443
}

resource "aws_vpc_security_group_egress_rule" "alb_to_app" {
  security_group_id            = aws_security_group.alb.id
  referenced_security_group_id = aws_security_group.app.id
  ip_protocol                  = "tcp"
  from_port                    = 80
  to_port                      = 80
}

resource "aws_security_group" "app" {
  name        = "${var.name}-app"
  description = "EC2: ALB -> 80 (Caddy) only"
  vpc_id      = aws_vpc.this.id

  tags = { Name = "${var.name}-app" }
}

resource "aws_vpc_security_group_ingress_rule" "app_from_alb" {
  security_group_id            = aws_security_group.app.id
  referenced_security_group_id = aws_security_group.alb.id
  ip_protocol                  = "tcp"
  from_port                    = 80
  to_port                      = 80
}

# 밖으로는 모두 (GHCR·GitHub·SSM·Debezium 플러그인 다운로드 등). 들어온 요청의 응답은 상태 저장이라 이 규칙과 무관
resource "aws_vpc_security_group_egress_rule" "app_all" {
  security_group_id = aws_security_group.app.id
  cidr_ipv4         = "0.0.0.0/0"
  ip_protocol       = "-1"
}
