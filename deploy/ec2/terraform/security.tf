# 보안 그룹 체인: CloudFront(원본 대역) → ALB(443) → EC2(Gateway 8000·8001, auth-service 8086·8087, ALB 보안 그룹에서만, ADR 0042).
# EC2 에 22 는 열지 않는다(접속은 SSM)
# DB·Kafka·관측성 포트는 compose 가 호스트에 열지 않는다(docker-compose.ec2.yml)

resource "aws_security_group" "alb" {
  name        = "${var.name}-alb"
  description = "ALB: internet -> 80/443"
  vpc_id      = aws_vpc.this.id

  tags = { Name = "${var.name}-alb" }
}

# CloudFront 가 원본(ALB)에 붙을 때 쓰는 주소들 (AWS 관리형 접두사 목록). 보안 그룹 규칙 한도를 많이 쓴다(약 55개로 센다).
# ALB 보안 그룹(들어오는 곳은 이것뿐, ADR 0039·0042)과 Gateway·auth-service 의 믿는 프록시(compute.tf CDN_TRUSTED_PROXIES)에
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
  for_each = local.backend_ports

  security_group_id            = aws_security_group.alb.id
  referenced_security_group_id = aws_security_group.app.id
  ip_protocol                  = "tcp"
  from_port                    = each.value.port
  to_port                      = each.value.port
}

resource "aws_security_group" "app" {
  name = "${var.name}-app"
  # 설명은 바꾸면 보안 그룹을 다시 만들어야 해서(EC2·ALB 에 붙어 있다) 예전 그대로 둔다. 실제 포트는 규칙이 정한다
  description = "EC2: ALB -> 80 (Caddy) only"
  vpc_id      = aws_vpc.this.id

  tags = { Name = "${var.name}-app" }
}

resource "aws_vpc_security_group_ingress_rule" "app_from_alb" {
  for_each = local.backend_ports

  security_group_id            = aws_security_group.app.id
  referenced_security_group_id = aws_security_group.alb.id
  ip_protocol                  = "tcp"
  from_port                    = each.value.port
  to_port                      = each.value.port
}

# 밖으로는 모두 (GHCR·GitHub·SSM·Debezium 플러그인 다운로드 등). 들어온 요청의 응답은 상태 저장이라 이 규칙과 무관
resource "aws_vpc_security_group_egress_rule" "app_all" {
  security_group_id = aws_security_group.app.id
  cidr_ipv4         = "0.0.0.0/0"
  ip_protocol       = "-1"
}
