output "bucket" {
  description = "상품 이미지·로그·trace 버킷"
  value       = aws_s3_bucket.data.id
}
