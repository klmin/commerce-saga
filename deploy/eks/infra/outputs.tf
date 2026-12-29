output "vpc_id" {
  description = "클러스터 VPC (scripts/eks-down.sh 가 남은 ALB·보안 그룹을 볼 때 쓴다)"
  value       = aws_vpc.this.id
}
