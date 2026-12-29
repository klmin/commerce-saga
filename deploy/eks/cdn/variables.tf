variable "account_id" {
  description = "만들 AWS 계정 번호. 지금 로그인한 계정이 다르면 멈춘다"
  type        = string

  validation {
    condition     = can(regex("^[0-9]{12}$", var.account_id))
    error_message = "12자리 AWS 계정 번호를 준다."
  }
}

variable "region" {
  description = "클러스터가 있는 리전"
  type        = string
  default     = "ap-northeast-2"
}

variable "name" {
  description = "리소스 이름 앞부분"
  type        = string
  default     = "orderly-eks"
}

variable "alb_name" {
  description = "클러스터가 만든 ALB 이름 (deploy/argocd/apps/values-eks.yaml 의 edge.alb.name)"
  type        = string
  default     = "orderly-eks"
}

variable "domains" {
  description = "화면 도메인 (values-eks.yaml 의 edge.host 와 같게)"
  type        = object({ web = string, admin = string, auth = string })
  default = {
    web   = "app-eks.klmin.dev"
    admin = "admin-eks.klmin.dev"
    auth  = "auth-eks.klmin.dev"
  }
}

variable "certificate_domain" {
  description = "us-east-1 ACM 인증서의 도메인. domains 를 모두 덮어야 한다"
  type        = string
  default     = "*.klmin.dev"
}
