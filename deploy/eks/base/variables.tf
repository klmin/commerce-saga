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

variable "bucket" {
  description = "저장소 버킷 이름(전 세계에서 하나). scripts/eks-up.sh 는 values-eks.yaml 의 이름을 넣는다"
  type        = string
  default     = "klmin-orderly-eks"
}
