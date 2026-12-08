# EC2 한 대 + 사이트 설정(Parameter Store)
# 서버는 처음 부팅 때 Docker·Compose 를 깔고 저장소를 clone 만 한다(user-data). 띄우는 것은 배포 워크플로가 한다

locals {
  scheme     = var.certificate_arn != "" ? "https" : "http"
  public_url = var.domain != "" ? "${local.scheme}://${var.domain}" : "http://${aws_lb.this.dns_name}"
  registry   = "ghcr.io/${lower(split("/", var.github_repo)[0])}/commerce-saga"

  # 경로 방식(한 주소에 /, /admin/, /auth/). infra/app-path.env 와 같은 값에 공개 주소만 다르다
  # deploy.sh 가 배포 때마다 읽어 compose 에 넘긴다 → 도메인을 바꾸면 apply 후 다시 배포하면 된다
  site_env = <<-EOT
    # Terraform 이 만든다 (deploy/ec2/terraform). 손으로 고치면 다음 apply 가 덮어쓴다
    REGISTRY=${local.registry}
    VPC_CIDR=${var.vpc_cidr}
    COOKIE_SECURE=${local.scheme == "https" ? "true" : "false"}
    CADDY_MODE=path
    PUBLIC_WEB_URL=${local.public_url}
    PUBLIC_ADMIN_URL=${local.public_url}/admin
    PUBLIC_AUTH_URL=${local.public_url}/auth
    ADMIN_CLIENT_HOST=
    GATEWAY_WEB_HOME=/
    GATEWAY_ADMIN_HOME=/admin/
    WEB_POST_LOGOUT_REDIRECT_URIS=${local.public_url}/,${local.public_url}/admin/
    ADMIN_BASE_PATH=/admin/
    AUTH_BASE_PATH=/auth/
  EOT
}

resource "aws_ssm_parameter" "site_env" {
  name  = "/${var.name}/ec2/site-env"
  type  = "String"
  value = local.site_env
}

# 최신 Amazon Linux 2023 (SSM 에이전트·AWS CLI 포함)
data "aws_ssm_parameter" "al2023" {
  name = "/aws/service/ami-amazon-linux-latest/al2023-ami-kernel-default-${var.instance_arch}"
}

resource "aws_instance" "app" {
  ami                  = data.aws_ssm_parameter.al2023.insecure_value
  instance_type        = var.instance_type
  iam_instance_profile = aws_iam_instance_profile.app.name

  subnet_id                   = var.private_app ? aws_subnet.private[0].id : aws_subnet.public[0].id
  associate_public_ip_address = !var.private_app
  vpc_security_group_ids      = [aws_security_group.app.id]

  # IMDSv2 만 (토큰 없는 메타데이터 요청 차단)
  metadata_options {
    http_tokens                 = "required"
    http_put_response_hop_limit = 2
  }

  root_block_device {
    volume_type = "gp3"
    volume_size = var.root_volume_gb
    encrypted   = true
  }

  user_data = templatefile("${path.module}/user-data.sh.tftpl", {
    region          = var.region
    site_env_param  = aws_ssm_parameter.site_env.name
    github_repo     = var.github_repo
    compose_version = var.compose_version
    buildx_version  = var.buildx_version
  })

  tags = { Name = var.name }

  # 데이터(Postgres·Kafka 등)가 루트 볼륨에 있다. 새 AMI·user-data 때문에 인스턴스가 교체되지 않게 한다
  lifecycle {
    ignore_changes = [ami, user_data]
  }

  # NAT 가 먼저 있어야 user-data 가 패키지·저장소를 받는다
  depends_on = [aws_route.private_nat, aws_route_table_association.private]
}
