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
  description = "Name·Project 태그"
  type        = string
  default     = "orderly-eks"
}

variable "cluster_name" {
  description = "클러스터 이름"
  type        = string
  default     = "orderly"
}

variable "kubernetes_version" {
  description = "EKS 버전. 1.35 의 표준 지원은 2027-03-27 까지"
  type        = string
  default     = "1.35"
}

variable "vpc_cidr" {
  type    = string
  default = "10.0.0.0/16"
}

variable "azs" {
  description = "가용 영역 2개 (ALB 와 EKS 의 최소)"
  type        = list(string)
  default     = ["ap-northeast-2a", "ap-northeast-2c"]
}

variable "node_instance_type" {
  description = "노드 크기. t3.medium 은 Pod 수와 메모리가 모자란다 (deploy/README.md)"
  type        = string
  default     = "t3.large"
}
