output "public_url" {
  description = "사용자 화면 주소 (경로 방식이면 /admin/·/auth/ 도 이 아래)"
  value       = local.public_url
}

output "alb_dns_name" {
  description = "도메인을 쓰면 DNS 에 CNAME 으로 이 주소를 건다(CloudFront 를 쓰면 cloudfront_domains 로)"
  value       = aws_lb.this.dns_name
}

output "instance_id" {
  description = "GitHub 저장소 변수 EC2_INSTANCE_ID"
  value       = aws_instance.app.id
}

output "deploy_role_arn" {
  description = "GitHub 저장소 변수 AWS_DEPLOY_ROLE_ARN"
  value       = aws_iam_role.deploy.arn
}

output "nat_public_ip" {
  description = "private_app=true 일 때 EC2 가 밖으로 나가는 IP (외부 서비스 IP 허용 목록에 넣는다)"
  value       = var.private_app ? aws_eip.nat[0].public_ip : null
}

output "ssm_shell" {
  description = "서버 셸 접속 (Session Manager 플러그인 필요)"
  value       = "aws ssm start-session --region ${var.region} --target ${aws_instance.app.id}"
}

output "ssm_grafana" {
  description = "Grafana 를 내 PC 의 http://localhost:3030 으로"
  value       = "aws ssm start-session --region ${var.region} --target ${aws_instance.app.id} --document-name AWS-StartPortForwardingSession --parameters portNumber=3030,localPortNumber=3030"
}

output "cloudfront_domains" {
  description = "CloudFront 를 쓰면 화면 도메인마다 DNS 에 CNAME 으로 걸 주소 (배포 하나라 셋 다 같다, ADR 0042)"
  value       = { for d in keys(local.screen_folders) : d => aws_cloudfront_distribution.screens[0].domain_name }
}

output "screens_bucket" {
  description = "화면 정적 파일 버킷 (GitHub 저장소 변수 SCREENS_BUCKET). CloudFront 를 안 쓰면 null"
  value       = local.cdn ? aws_s3_bucket.screens[0].bucket : null
}

output "screens_on_s3" {
  description = "CloudFront 가 화면 셋을 S3 에서 내는가. false 면 ALB → Caddy → nginx"
  value       = var.screens_on_s3
}

output "toss_secret_key_param" {
  description = "payment_gateway = toss 면 토스 테스트 비밀 키(test_gsk_…)를 넣을 SecureString 파라미터. 값은 Terraform 밖에서 넣는다 (deploy/ec2/README.md). fake 면 null"
  value       = var.payment_gateway == "toss" ? local.toss_secret_key_param : null
}
