# 두 역할
#   app   : EC2 가 쓰는 역할 (인스턴스 프로파일). SSM 에이전트 연결 + 사이트 설정(Parameter Store) 읽기,
#           payment_gateway = toss 면 토스 비밀 키 파라미터 하나 (ADR 0043),
#           email_verification 이면 SES 발송(보내는 주소 하나)과 켠 소셜 회사의 client secret 파라미터 (ADR 0044),
#           observability_bucket 이 있으면 그 버킷의 loki/·tempo/ (ADR 0040)
#   deploy: GitHub Actions 가 OIDC 로 빌려 쓰는 역할. 이 EC2 에만 SSM Run Command 를 보낼 수 있고,
#           CloudFront 를 쓰면 화면 버킷에 파일을 올릴 수 있다(ADR 0039. 지우기는 없다)
# 액세스 키는 어디에도 만들지 않는다

data "aws_iam_policy_document" "ec2_assume" {
  statement {
    actions = ["sts:AssumeRole"]
    principals {
      type        = "Service"
      identifiers = ["ec2.amazonaws.com"]
    }
  }
}

resource "aws_iam_role" "app" {
  name               = "${var.name}-ec2"
  assume_role_policy = data.aws_iam_policy_document.ec2_assume.json
}

# Session Manager 접속, Run Command 수신
resource "aws_iam_role_policy_attachment" "app_ssm" {
  role       = aws_iam_role.app.name
  policy_arn = "arn:aws:iam::aws:policy/AmazonSSMManagedInstanceCore"
}

data "aws_iam_policy_document" "app_site_env" {
  statement {
    actions   = ["ssm:GetParameter"]
    resources = [aws_ssm_parameter.site_env.arn]
  }
}

resource "aws_iam_role_policy" "app_site_env" {
  name   = "read-site-env"
  role   = aws_iam_role.app.id
  policy = data.aws_iam_policy_document.app_site_env.json
}

# Loki·Tempo 저장 (ADR 0040). 이미 있는 버킷을 같이 쓰므로 loki/·tempo/ 아래만. 버킷 정책·수명 주기는 건드리지 않는다
# (수명 주기 설정은 버킷에 하나뿐이라 여기서 쓰면 그 버킷의 다른 규칙을 덮는다. 보존은 Loki·Tempo compactor 가 지킨다)
data "aws_s3_bucket" "observability" {
  count = var.observability_bucket != "" ? 1 : 0

  bucket = var.observability_bucket
}

data "aws_iam_policy_document" "app_observability" {
  count = var.observability_bucket != "" ? 1 : 0

  statement {
    actions   = ["s3:GetObject", "s3:PutObject", "s3:DeleteObject"]
    resources = [for p in local.observability_prefixes : "${data.aws_s3_bucket.observability[0].arn}/${p}/*"]
  }
  # 목록은 접두사 조건 없이 이 버킷 하나에만. S3 는 버킷 ListBucket 권한이 없으면 없는 객체 조회에 404 대신 403 을 낸다.
  # 객체 조회에는 s3:prefix 가 없어 조건부 권한이 적용되지 않으므로, 조건을 걸면 Tempo 가 "없음"(compaction 으로 사라진 meta.json 등)을
  # 권한 오류로 받는다. 대신 이 역할은 버킷의 다른 키 이름도 볼 수 있다(내용은 못 읽는다)
  statement {
    actions   = ["s3:ListBucket"]
    resources = [data.aws_s3_bucket.observability[0].arn]
  }
}

locals {
  observability_prefixes = ["loki", "tempo"]
}

resource "aws_iam_role_policy" "app_observability" {
  count = var.observability_bucket != "" ? 1 : 0

  name   = "s3-observability"
  role   = aws_iam_role.app.id
  policy = data.aws_iam_policy_document.app_observability[0].json
}

resource "aws_iam_instance_profile" "app" {
  name = "${var.name}-ec2"
  role = aws_iam_role.app.name
}

# --- GitHub Actions (OIDC) ---

resource "aws_iam_openid_connect_provider" "github" {
  count = var.create_github_oidc_provider ? 1 : 0

  url            = "https://token.actions.githubusercontent.com"
  client_id_list = ["sts.amazonaws.com"]
}

data "aws_iam_openid_connect_provider" "github" {
  count = var.create_github_oidc_provider ? 0 : 1

  url = "https://token.actions.githubusercontent.com"
}

locals {
  github_oidc_arn = var.create_github_oidc_provider ? aws_iam_openid_connect_provider.github[0].arn : data.aws_iam_openid_connect_provider.github[0].arn
}

# 이 저장소의 이 environment 에서 돈 잡만 (PR·다른 브랜치·포크에서는 역할을 못 빌린다)
data "aws_iam_policy_document" "github_assume" {
  statement {
    actions = ["sts:AssumeRoleWithWebIdentity"]
    principals {
      type        = "Federated"
      identifiers = [local.github_oidc_arn]
    }
    condition {
      test     = "StringEquals"
      variable = "token.actions.githubusercontent.com:aud"
      values   = ["sts.amazonaws.com"]
    }
    condition {
      test     = "StringEquals"
      variable = "token.actions.githubusercontent.com:sub"
      values   = ["repo:${var.github_repo}:environment:${var.github_environment}"]
    }
  }
}

resource "aws_iam_role" "deploy" {
  name                 = "${var.name}-github-deploy"
  assume_role_policy   = data.aws_iam_policy_document.github_assume.json
  max_session_duration = 3600
}

data "aws_iam_policy_document" "deploy" {
  # 셸 명령 문서 + 이 인스턴스 조합만
  statement {
    actions = ["ssm:SendCommand"]
    resources = [
      "arn:aws:ssm:${var.region}::document/AWS-RunShellScript",
      aws_instance.app.arn,
    ]
  }
  # 결과 조회·취소 (리소스 단위 권한이 없는 API)
  statement {
    actions   = ["ssm:GetCommandInvocation", "ssm:ListCommandInvocations", "ssm:CancelCommand"]
    resources = ["*"]
  }
}

resource "aws_iam_role_policy" "deploy" {
  name   = "ssm-deploy"
  role   = aws_iam_role.deploy.id
  policy = data.aws_iam_policy_document.deploy.json
}

# 화면 정적 파일 올리기 (deploy-ec2 가 release 이미지에서 꺼내 올린다). 자산을 지우지 않으므로 DeleteObject 는 없다
data "aws_iam_policy_document" "deploy_screens" {
  count = local.cdn ? 1 : 0

  statement {
    actions   = ["s3:PutObject"]
    resources = ["${aws_s3_bucket.screens[0].arn}/*"]
  }
  statement {
    actions   = ["s3:ListBucket"]
    resources = [aws_s3_bucket.screens[0].arn]
  }
}

resource "aws_iam_role_policy" "deploy_screens" {
  count = local.cdn ? 1 : 0

  name   = "s3-screens-upload"
  role   = aws_iam_role.deploy.id
  policy = data.aws_iam_policy_document.deploy_screens[0].json
}

# 토스 비밀 키 (ADR 0043). payment_gateway = toss 일 때만 그 SecureString 파라미터 하나를 읽는다.
# 기본 키(aws/ssm)로 암호화하면 KMS 권한은 따로 필요 없다(키 정책이 이 계정의 SSM 경유 복호화를 허용)
data "aws_iam_policy_document" "app_toss_secret" {
  count = var.payment_gateway == "toss" ? 1 : 0

  statement {
    actions   = ["ssm:GetParameter"]
    resources = ["arn:aws:ssm:${var.region}:${data.aws_caller_identity.current.account_id}:parameter${local.toss_secret_key_param}"]
  }
}

resource "aws_iam_role_policy" "app_toss_secret" {
  count = var.payment_gateway == "toss" ? 1 : 0

  name   = "read-toss-secret-key"
  role   = aws_iam_role.app.id
  policy = data.aws_iam_policy_document.app_toss_secret[0].json
}

# 이메일 인증·소셜 로그인 (ADR 0044). 메일은 SMTP 비밀번호 파라미터 하나만 읽거나(mail_smtp), SES 로 보내는 도메인·주소 하나로만 보낸다. client secret 은 켠 회사의 파라미터만 읽는다
data "aws_iam_policy_document" "app_mail" {
  count = var.email_verification ? 1 : 0

  dynamic "statement" {
    for_each = var.mail_smtp == null ? [1] : []
    content {
      actions   = ["ses:SendEmail"]
      resources = ["arn:aws:ses:${var.region}:${data.aws_caller_identity.current.account_id}:identity/${split("@", var.mail_from)[1]}"]
      condition {
        test     = "StringEquals"
        variable = "ses:FromAddress"
        values   = [var.mail_from]
      }
    }
  }
  dynamic "statement" {
    for_each = var.mail_smtp != null ? [1] : []
    content {
      actions   = ["ssm:GetParameter"]
      resources = ["arn:aws:ssm:${var.region}:${data.aws_caller_identity.current.account_id}:parameter${local.smtp_password_param}"]
    }
  }
}

resource "aws_iam_role_policy" "app_mail" {
  count = var.email_verification ? 1 : 0

  name   = "send-mail"
  role   = aws_iam_role.app.id
  policy = data.aws_iam_policy_document.app_mail[0].json
}

data "aws_iam_policy_document" "app_social_secrets" {
  count = length(var.social_providers) > 0 ? 1 : 0

  statement {
    actions   = ["ssm:GetParameter"]
    resources = [for param in values(local.social_secret_params) : "arn:aws:ssm:${var.region}:${data.aws_caller_identity.current.account_id}:parameter${param}"]
  }
}

resource "aws_iam_role_policy" "app_social_secrets" {
  count = length(var.social_providers) > 0 ? 1 : 0

  name   = "read-social-client-secrets"
  role   = aws_iam_role.app.id
  policy = data.aws_iam_policy_document.app_social_secrets[0].json
}

# 경보 웹훅 (ADR 0013). 켰을 때만 그 파라미터 하나를 읽는다
data "aws_iam_policy_document" "app_discord_webhook" {
  count = var.discord_alerts ? 1 : 0

  statement {
    actions   = ["ssm:GetParameter"]
    resources = ["arn:aws:ssm:${var.region}:${data.aws_caller_identity.current.account_id}:parameter${local.discord_webhook_param}"]
  }
}

resource "aws_iam_role_policy" "app_discord_webhook" {
  count = var.discord_alerts ? 1 : 0

  name   = "read-discord-webhook"
  role   = aws_iam_role.app.id
  policy = data.aws_iam_policy_document.app_discord_webhook[0].json
}

# 첫 최고 관리자의 비밀번호 (ADR 0066). 켰을 때만 그 파라미터 하나를 읽는다
data "aws_iam_policy_document" "app_bootstrap_admin" {
  count = var.bootstrap_admin ? 1 : 0

  statement {
    actions   = ["ssm:GetParameter"]
    resources = ["arn:aws:ssm:${var.region}:${data.aws_caller_identity.current.account_id}:parameter${local.bootstrap_admin_password_param}"]
  }
}

resource "aws_iam_role_policy" "app_bootstrap_admin" {
  count = var.bootstrap_admin ? 1 : 0

  name   = "read-bootstrap-admin-password"
  role   = aws_iam_role.app.id
  policy = data.aws_iam_policy_document.app_bootstrap_admin[0].json
}
