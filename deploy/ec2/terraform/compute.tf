# EC2 한 대 + 사이트 설정(Parameter Store)
# 서버는 처음 부팅 때 Docker·Compose 를 깔고 저장소를 clone 만 한다(user-data). 띄우는 것은 배포 워크플로가 한다

locals {
  scheme     = var.certificate_arn != "" ? "https" : "http"
  public_url = var.domain != "" ? "${local.scheme}://${var.domain}" : "http://${aws_lb.this.dns_name}"
  registry   = "ghcr.io/${lower(split("/", var.github_repo)[0])}/commerce-saga"

  # 호스트 방식(도메인 셋)만 (ADR 0037·0042: 경로 방식은 Caddy 가 필요해 EC2 에서는 없다. alb.tf precondition)
  # deploy.sh 가 배포 때마다 읽어 compose 에 넘긴다 → 도메인을 바꾸면 apply 후 다시 배포하면 된다
  host_mode = var.domain != "" && var.admin_domain != "" && var.auth_domain != ""
  admin_url = "${local.scheme}://${var.admin_domain}"
  auth_url  = "${local.scheme}://${var.auth_domain}"
  mode_env = [
    "ADMIN_CLIENT_HOST=${lower(var.admin_domain)}",
    "GATEWAY_WEB_HOME=${local.public_url}/",
    "GATEWAY_ADMIN_HOME=${local.admin_url}/",
    "WEB_POST_LOGOUT_REDIRECT_URIS=${local.public_url}/",
  ]
  site_env = join("\n", concat([
    "# Terraform 이 만든다 (deploy/ec2/terraform). 손으로 고치면 다음 apply 가 덮어쓴다",
    "REGISTRY=${local.registry}",
    "COOKIE_SECURE=${local.scheme == "https" ? "true" : "false"}",
    "PUBLIC_WEB_URL=${local.public_url}",
    "PUBLIC_ADMIN_URL=${local.admin_url}",
    "PUBLIC_AUTH_URL=${local.auth_url}",
    # 경보 문턱값 프로필 (ADR 0013 "경보 문턱값"). Prometheus entrypoint 가 infra/prometheus/alert-profiles/<프로필>.env 로 규칙을 채운다
    "ALERT_PROFILE=${var.alert_profile}",
    # ALB 가 X-Forwarded-For 에 CloudFront 원본 주소를 붙인다. Gateway·auth-service 가 그 주소를 건너뛰어야
    # 실제 사용자 IP 로 rate limit·로그인 잠금을 센다(docker-compose.ec2.yml). CloudFront 는 사용자 주소를 붙인 뒤 넘기므로
    # 그 왼쪽(브라우저가 넣은 값)까지는 가지 않는다. 목록은 AWS 가 바꾼다: 가끔 apply 후 다시 배포한다
    "CDN_TRUSTED_PROXIES=${local.cdn ? join(",", sort([for e in data.aws_ec2_managed_prefix_list.cloudfront[0].entries : e.cidr])) : ""}",
  ], [for k in sort(keys(var.alert_overrides)) : "${k}=${var.alert_overrides[k]}"], local.alert_env, local.mode_env, local.observability_env, local.payment_env, local.account_env, local.bootstrap_admin_env, [""]))

  # 경보 문턱값 이름 (alert_overrides 검사). 프로필 파일이 기준이다: 이름을 더하면 여기도 따라온다
  alert_threshold_names = regexall("(?m)^(ALERT_[A-Z0-9_]+)=", file("${path.module}/../../../infra/prometheus/alert-profiles/prod.env"))[*][0]

  # 경보를 보낼 Discord 웹훅 (ADR 0013 "경보 전달"). 주소가 비밀값이라 SecureString 파라미터 이름만 넣고 값은 사람이 넣는다
  discord_webhook_param = "/${var.name}/ec2/discord-webhook-url"
  alert_env             = var.discord_alerts ? ["DISCORD_WEBHOOK_PARAM=${local.discord_webhook_param}"] : []

  # 첫 최고 관리자 (ADR 0066). 비밀번호는 SecureString 파라미터 이름만 넣고 값은 사람이 넣는다
  bootstrap_admin_password_param = "/${var.name}/ec2/bootstrap-admin-password"
  bootstrap_admin_env            = var.bootstrap_admin ? ["BOOTSTRAP_ADMIN_PASSWORD_PARAM=${local.bootstrap_admin_password_param}"] : []

  # 결제 PG (ADR 0043). 비밀 키는 사이트 설정(String)에 넣지 않고 SecureString 파라미터 이름만 넣는다.
  # 파라미터는 사람이 put-parameter 로 만든다(값이 Terraform state 에 남지 않게). deploy.sh 가 배포 때 복호화해 payment-service 에만 넘긴다
  toss_secret_key_param = "/${var.name}/ec2/toss-secret-key"
  payment_env = var.payment_gateway == "toss" ? [
    "PAYMENT_GATEWAY=toss",
    "TOSS_CLIENT_KEY=${var.toss_client_key}",
    "TOSS_SECRET_KEY_PARAM=${local.toss_secret_key_param}",
  ] : ["PAYMENT_GATEWAY=fake"]

  # 이메일 인증·소셜 로그인 (ADR 0044). 메일은 mail_smtp 의 서비스(Resend)로, 없으면 이 리전의 SES 로 인스턴스 역할이 보낸다(키 없음).
  # SMTP 비밀번호와 소셜 client secret 은 토스 비밀 키처럼 SecureString 파라미터 이름만 넣고 값은 사람이 넣는다
  social_secret_params = { for p in keys(var.social_providers) : p => "/${var.name}/ec2/${p}-client-secret" }
  smtp_password_param  = "/${var.name}/ec2/smtp-password"
  mail_env = var.mail_smtp != null ? [
    "MAIL_SENDER=smtp",
    "MAIL_SMTP_HOST=${var.mail_smtp.host}",
    "MAIL_SMTP_PORT=${var.mail_smtp.port}",
    "MAIL_SMTP_USERNAME=${var.mail_smtp.username}",
    "MAIL_SMTP_PASSWORD_PARAM=${local.smtp_password_param}",
    ] : [
    "MAIL_SENDER=ses",
    "MAIL_SES_REGION=${var.region}",
  ]
  account_env = var.email_verification ? concat(
    ["EMAIL_VERIFICATION=true", "MAIL_FROM=${var.mail_from}"],
    local.mail_env,
    flatten([for p, app in var.social_providers : [
      "AUTH_${upper(p)}_CLIENT_ID=${app.client_id}",
      "AUTH_${upper(p)}_CLIENT_SECRET_PARAM=${local.social_secret_params[p]}",
    ]]),
    [for p, app in var.social_providers : "AUTH_KAKAO_SCOPES=${app.scopes}" if app.scopes != ""],
  ) : ["EMAIL_VERIFICATION=false"]

  # Loki·Tempo S3 저장 (ADR 0040). deploy.sh 는 OBS_BUCKET 이 있으면 infra/docker-compose.obs-s3.yml 을 붙인다.
  # 리전은 버킷의 것(EC2 와 다를 수 있다). 키는 넣지 않는다: 인스턴스 역할(IMDS)로 간다
  observability_env = var.observability_bucket != "" ? [
    "OBS_BUCKET=${var.observability_bucket}",
    "OBS_S3_REGION=${data.aws_s3_bucket.observability[0].bucket_region}",
    "OBS_S3_ENDPOINT=s3.${data.aws_s3_bucket.observability[0].bucket_region}.amazonaws.com",
    "OBS_S3_INSECURE=false",
  ] : []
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
