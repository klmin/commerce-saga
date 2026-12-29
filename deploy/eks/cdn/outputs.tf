output "cname_target" {
  description = "DNS 에서 세 도메인을 CNAME 으로 연결할 주소"
  value       = aws_cloudfront_distribution.this.domain_name
}

output "screens_bucket" {
  description = "화면 파일을 올릴 버킷 (deploy/ec2/upload-screens.sh)"
  value       = aws_s3_bucket.screens.id
}

output "vpc_origin_id" {
  description = "ALB 로 가는 VPC 오리진"
  value       = aws_cloudfront_vpc_origin.alb.id
}
