output "public_url" {
  description = "사용자 화면 주소 (경로 방식이면 /admin/·/auth/ 도 이 아래)"
  value       = local.public_url
}

output "alb_dns_name" {
  description = "CloudFront 의 원본. DNS 는 cloudfront_domains 로 건다 (check-cdn.sh 의 ALB 직접 요청 확인에 쓴다)"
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
  description = "화면 도메인마다 DNS 에 CNAME 으로 걸 주소 (배포 하나라 셋 다 같다, ADR 0042)"
  value       = { for d in keys(local.screen_folders) : d => aws_cloudfront_distribution.screens[0].domain_name }
}

output "screens_bucket" {
  description = "화면 정적 파일 버킷 (GitHub 저장소 변수 SCREENS_BUCKET)"
  value       = local.cdn ? aws_s3_bucket.screens[0].bucket : null
}

output "toss_secret_key_param" {
  description = "payment_gateway = toss 면 토스 테스트 비밀 키(test_gsk_…)를 넣을 SecureString 파라미터. 값은 Terraform 밖에서 넣는다 (deploy/ec2/README.md). fake 면 null"
  value       = var.payment_gateway == "toss" ? local.toss_secret_key_param : null
}

output "social_secret_params" {
  description = "social_providers 에 넣은 회사마다 client secret 을 넣을 SecureString 파라미터. 값은 Terraform 밖에서 넣는다 (deploy/ec2/README.md)"
  value       = local.social_secret_params
}

output "smtp_password_param" {
  description = "mail_smtp 를 쓰면 SMTP 비밀번호(Resend 는 API 키)를 넣을 SecureString 파라미터. 값은 Terraform 밖에서 넣는다 (deploy/ec2/README.md). SES 면 null"
  value       = var.mail_smtp != null ? local.smtp_password_param : null
}

output "discord_webhook_param" {
  description = "discord_alerts = true 면 Discord 웹훅 주소를 넣을 SecureString 파라미터. 값은 Terraform 밖에서 넣는다 (deploy/ec2/README.md). 아니면 null"
  value       = var.discord_alerts ? local.discord_webhook_param : null
}

output "bootstrap_admin_password_param" {
  description = "bootstrap_admin = true 면 첫 최고 관리자의 비밀번호를 넣을 SecureString 파라미터. 값은 Terraform 밖에서 넣는다 (deploy/ec2/README.md). 아니면 null"
  value       = var.bootstrap_admin ? local.bootstrap_admin_password_param : null
}
