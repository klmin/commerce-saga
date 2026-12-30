variable "region" {
  description = "AWS 리전"
  type        = string
  default     = "ap-northeast-2"
}

variable "name" {
  description = "리소스 이름 앞부분 (ALB 이름 제한 때문에 짧게)"
  type        = string
  default     = "commerce-saga"
}

variable "azs" {
  description = "서브넷을 둘 AZ 2개. ALB 가 최소 2개 AZ 를 요구한다"
  type        = list(string)
  default     = ["ap-northeast-2a", "ap-northeast-2c"]
}

variable "vpc_cidr" {
  description = "VPC 대역. public 은 x.x.0.0/24·x.x.1.0/24, private 은 x.x.10.0/24·x.x.11.0/24"
  type        = string
  default     = "10.0.0.0/16"
}

variable "private_app" {
  description = <<-EOT
    true: EC2 를 private 서브넷에 두고 NAT Gateway 로 밖에 나간다 (정석, NAT 비용 월 약 $40 이상).
    false: EC2 를 public 서브넷에 public IP 와 함께 둔다 (NAT 없음). 보안 그룹이 ALB 에서 오는 80 만 받는다.
  EOT
  type        = bool
  default     = true
}

variable "instance_type" {
  description = "서비스 9개 JVM + Kafka·Connect·Elasticsearch·관측성 = 실사용 약 10GiB. 16GiB 아래는 모자란다"
  type        = string
  default     = "t4g.xlarge"
}

variable "instance_arch" {
  description = "AMI 아키텍처. t4g·m7g 등 Graviton 은 arm64, t3·m7i 등은 x86_64 (GHCR 이미지는 둘 다 있다)"
  type        = string
  default     = "arm64"

  validation {
    condition     = contains(["arm64", "x86_64"], var.instance_arch)
    error_message = "arm64 또는 x86_64"
  }
}

variable "root_volume_gb" {
  description = "루트 EBS (gp3). Docker 이미지·Postgres·Kafka·ES·관측성 데이터가 모두 여기에 쌓인다"
  type        = number
  default     = 50
}

variable "compose_version" {
  description = "서버에 설치할 Docker Compose 플러그인 (Amazon Linux 저장소에 없어 GitHub 릴리스에서 받는다)"
  type        = string
  default     = "v5.7.0"
}

variable "buildx_version" {
  description = "서버에 설치할 Docker Buildx 플러그인. Compose v5 의 build 가 0.17+ 를 요구하는데 Amazon Linux 의 docker 패키지에 든 것은 그보다 낮다"
  type        = string
  default     = "v0.39.1"
}

variable "domain" {
  description = "공개 도메인 (예: shop.example.com). 비우면 ALB 주소(http://xxx.elb.amazonaws.com)로 연다"
  type        = string
  default     = ""
}

variable "admin_domain" {
  description = "관리자 화면 도메인 (예: admin.example.com). admin_domain·auth_domain 이 둘 다 있으면 호스트 방식, 아니면 경로 방식 (ADR 0037)"
  type        = string
  default     = ""
}

variable "auth_domain" {
  description = "인증(SAS·로그인 화면) 도메인 (예: auth.example.com). admin_domain 과 함께 쓴다"
  type        = string
  default     = ""
}

variable "certificate_arn" {
  description = "ACM 인증서 ARN (domain 용, 같은 리전). 있으면 443 리스너를 열고 80 은 https 로 돌린다"
  type        = string
  default     = ""
}

variable "cloudfront_certificate_arn" {
  description = "CloudFront 용 ACM 인증서 ARN (반드시 us-east-1, 세 도메인을 덮게). 호스트 방식 + certificate_arn 과 함께 필수 (ADR 0039·0042)"
  type        = string
  default     = ""

  validation {
    condition     = var.cloudfront_certificate_arn == "" || can(regex("^arn:aws:acm:us-east-1:", var.cloudfront_certificate_arn))
    error_message = "CloudFront 인증서는 us-east-1 리전의 ACM 인증서여야 한다."
  }
}

variable "screens_on_s3" {
  description = "CloudFront 가 화면 셋(web·admin·auth)을 S3 에서 낸다. EC2 에 화면 컨테이너가 없어(ADR 0042 42-2) true 여야 plan 이 된다. 42-1 에서 옮길 때 켠 것을 확인하는 값"
  type        = bool
  default     = false
}

variable "observability_bucket" {
  description = "Loki·Tempo 를 저장할 이미 있는 S3 버킷 (예: tfd-dev). 그 버킷의 loki/·tempo/ 아래만 쓴다. 비우면 서버 디스크 (ADR 0040)"
  type        = string
  default     = ""
}

variable "alert_profile" {
  description = "경보 문턱값 프로필: prod(운영 값) 또는 demo(로컬·CI 의 짧은 값, 시연용). infra/prometheus/alert-profiles/ (ADR 0013 \"경보 문턱값\")"
  type        = string
  default     = "prod"

  validation {
    condition     = contains(["prod", "demo"], var.alert_profile)
    error_message = "alert_profile 은 prod 또는 demo"
  }
}

variable "alert_overrides" {
  description = "경보 문턱값 하나씩 바꾸기 (예: { ALERT_CONSUMER_LAG = \"5000\" }). 이름은 infra/prometheus/alert-profiles/*.env 와 같고 값은 숫자·시간 단위"
  type        = map(string)
  default     = {}

  validation {
    condition     = alltrue([for k, v in var.alert_overrides : contains(local.alert_threshold_names, k) && can(regex("^[0-9]+(\\.[0-9]+)?(ms|s|m|h|d)?$", v))])
    error_message = "alert_overrides 의 이름은 alert-profiles/*.env 에 있는 것, 값은 숫자·시간 단위 (예: 5000, 2m)"
  }
}

variable "discord_alerts" {
  description = "경보를 Discord 로 보낸다. 웹훅 주소는 outputs discord_webhook_param 의 SecureString 파라미터에 넣는다 (ADR 0013)"
  type        = bool
  default     = false
}

variable "bootstrap_admin" {
  description = "최고 관리자가 없으면 orderly_owner 를 저절로 만든다. 비밀번호는 outputs bootstrap_admin_password_param 의 SecureString 파라미터에 넣는다 (ADR 0066)"
  type        = bool
  default     = false
}

variable "alb_cloudfront_only" {
  description = "ALB 가 우리 CloudFront 를 거친 요청만 받는다(들어오는 대역 = CloudFront 접두사 목록, 비밀 헤더가 없으면 403). 앞단 헤더 정리를 CloudFront 가 하므로 true 여야 plan 이 된다 (ADR 0039·0042)"
  type        = bool
  default     = false
}

variable "github_repo" {
  description = "배포 역할을 쓸 저장소 (owner/name). 서버도 이 저장소를 clone 한다(public)"
  type        = string
  default     = "klmin/commerce-saga"
}

variable "github_environment" {
  description = "배포 워크플로의 GitHub environment. OIDC 토큰의 sub 가 repo:<저장소>:environment:<이것> 일 때만 역할을 준다"
  type        = string
  default     = "ec2"
}

variable "create_github_oidc_provider" {
  description = "GitHub OIDC 공급자는 계정에 하나. 이미 있으면 false (있는 것을 찾아 쓴다)"
  type        = bool
  default     = true
}

variable "payment_gateway" {
  description = "결제 PG: fake(가짜 PG, 화면에 테스트 결제 버튼) 또는 toss(토스페이먼츠 테스트 결제, ADR 0043). toss 면 toss_client_key 와 Parameter Store 의 비밀 키(outputs toss_secret_key_param)가 있어야 한다"
  type        = string
  default     = "fake"

  validation {
    condition     = contains(["fake", "toss"], var.payment_gateway)
    error_message = "payment_gateway 는 fake 또는 toss"
  }
}

variable "toss_client_key" {
  description = "토스 테스트 클라이언트 키 (공개 값). payment_gateway = toss 일 때. 결제위젯 연동 키 test_gck_… 면 화면이 결제위젯, API 개별 연동 키 test_ck_… 면 결제창을 연다. 테스트 키만 받는다 (라이브 키는 실결제)"
  type        = string
  default     = ""

  validation {
    condition     = var.payment_gateway != "toss" || can(regex("^test_g?ck_[A-Za-z0-9_]+$", var.toss_client_key))
    error_message = "payment_gateway = toss 면 toss_client_key 에 토스 테스트 클라이언트 키(test_gck_… 또는 test_ck_…)"
  }
}

variable "email_verification" {
  description = "가입 이메일 인증·비밀번호 찾기·내 계정 메뉴를 켠다 (ADR 0044). 메일은 mail_smtp 의 서비스로 보내고, 없으면 이 리전의 SES 로 보낸다. mail_from 의 도메인이 그 서비스에서 확인돼 있어야 한다"
  type        = bool
  default     = false
}

variable "mail_smtp" {
  description = "메일을 보낼 SMTP 서비스 (STARTTLS). Resend 는 { host = \"smtp.resend.com\", username = \"resend\" }. 비밀번호(API 키)는 outputs smtp_password_param 의 SecureString 파라미터에 넣는다. null 이면 SES"
  type = object({
    host     = string
    port     = optional(number, 587)
    username = string
  })
  default = null

  validation {
    condition     = var.mail_smtp == null || var.email_verification
    error_message = "mail_smtp 는 email_verification = true 일 때만 쓴다"
  }
}

variable "mail_from" {
  description = "메일을 보내는 주소. SES 면 인스턴스 역할은 이 주소로만 보낼 수 있다"
  type        = string
  default     = "no-reply@klmin.dev"

  validation {
    condition     = can(regex("^[a-z0-9._+-]+@[a-z0-9.-]+$", var.mail_from))
    error_message = "mail_from 은 소문자 이메일 주소"
  }
}

variable "social_providers" {
  description = "소셜 로그인에 쓸 앱 (google·kakao·naver). client_id 는 공개 값이고, client secret 은 outputs social_secret_params 의 SecureString 파라미터에 넣는다. scopes 는 kakao 만: 비즈 앱이 아니면 \"openid\""
  type = map(object({
    client_id = string
    scopes    = optional(string, "")
  }))
  default = {}

  validation {
    condition     = length(setsubtract(keys(var.social_providers), ["google", "kakao", "naver"])) == 0
    error_message = "social_providers 의 이름은 google·kakao·naver"
  }
  validation {
    condition     = alltrue([for app in values(var.social_providers) : can(regex("^[A-Za-z0-9._-]+$", app.client_id))])
    error_message = "client_id 는 영문·숫자·'.'·'_'·'-' 만"
  }
  validation {
    condition     = alltrue([for p, app in var.social_providers : app.scopes == "" || (p == "kakao" && can(regex("^[a-z_]+(,[a-z_]+)*$", app.scopes)))])
    error_message = "scopes 는 kakao 만, 쉼표로 나눈다 (예: openid)"
  }
  validation {
    condition     = var.email_verification || length(var.social_providers) == 0
    error_message = "소셜 가입은 이메일 인증으로 끝나므로 email_verification = true 가 필요하다"
  }
}
