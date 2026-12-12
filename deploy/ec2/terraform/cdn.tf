# CloudFront → (화면 정적 파일: S3, 나머지: ALB) (ADR 0039)
#
# 호스트 방식(도메인 셋) + ALB 인증서 + CloudFront 인증서(us-east-1)가 모두 있을 때만 만든다(local.cdn).
# 도메인마다 배포 하나. 기본 동작은 s3_screens 에 있으면 S3 의 <화면>/, 없으면 지금처럼 ALB(→ Caddy → nginx).
# Gateway·SAS 경로는 늘 ALB 다. 경로 목록은 infra/caddy/Caddyfile.host 의 @scg·@sas 와 같게 둔다(한쪽을 고치면 다른 쪽도)

locals {
  cdn = local.host_mode && var.certificate_arn != "" && var.cloudfront_certificate_arn != ""

  screen_domains = local.cdn ? {
    web   = var.domain
    admin = var.admin_domain
    auth  = var.auth_domain
  } : {}

  # 화면 도메인에서 ALB 로 보낼 경로 (Caddyfile.host @scg / @sas)
  scg_paths = ["/api/*", "/oauth2/authorization/*", "/login/oauth2/code/*", "/logout"]
  sas_paths = ["/oauth2/*", "/.well-known/*", "/userinfo", "/connect/logout", "/login", "/signup", "/csrf", "/sessions", "/sessions/*"]
  alb_paths = {
    web   = local.scg_paths
    admin = local.scg_paths
    auth  = local.sas_paths
  }

  origin_verify_header = "X-Origin-Verify"
}

data "aws_caller_identity" "current" {}

# --- S3: 비공개 버킷 하나, 화면마다 앞 경로(web/·admin/·auth/). CloudFront(OAC)만 읽는다 ---

resource "aws_s3_bucket" "screens" {
  count = local.cdn ? 1 : 0

  bucket = "${var.name}-screens-${data.aws_caller_identity.current.account_id}"
}

resource "aws_s3_bucket_public_access_block" "screens" {
  count = local.cdn ? 1 : 0

  bucket                  = aws_s3_bucket.screens[0].id
  block_public_acls       = true
  block_public_policy     = true
  ignore_public_acls      = true
  restrict_public_buckets = true
}

resource "aws_s3_bucket_ownership_controls" "screens" {
  count = local.cdn ? 1 : 0

  bucket = aws_s3_bucket.screens[0].id
  rule {
    object_ownership = "BucketOwnerEnforced"
  }
}

resource "aws_cloudfront_origin_access_control" "screens" {
  count = local.cdn ? 1 : 0

  name                              = "${var.name}-screens"
  origin_access_control_origin_type = "s3"
  signing_behavior                  = "always"
  signing_protocol                  = "sigv4"
}

# 이 배포들만 읽는다. ListBucket 이 있어야 없는 파일이 403 이 아니라 404 다(nginx 와 같게)
data "aws_iam_policy_document" "screens_bucket" {
  count = local.cdn ? 1 : 0

  statement {
    actions   = ["s3:GetObject"]
    resources = ["${aws_s3_bucket.screens[0].arn}/*"]
    principals {
      type        = "Service"
      identifiers = ["cloudfront.amazonaws.com"]
    }
    condition {
      test     = "StringEquals"
      variable = "AWS:SourceArn"
      values   = [for d in aws_cloudfront_distribution.screen : d.arn]
    }
  }
  statement {
    actions   = ["s3:ListBucket"]
    resources = [aws_s3_bucket.screens[0].arn]
    principals {
      type        = "Service"
      identifiers = ["cloudfront.amazonaws.com"]
    }
    condition {
      test     = "StringEquals"
      variable = "AWS:SourceArn"
      values   = [for d in aws_cloudfront_distribution.screen : d.arn]
    }
  }
}

resource "aws_s3_bucket_policy" "screens" {
  count = local.cdn ? 1 : 0

  bucket = aws_s3_bucket.screens[0].id
  policy = data.aws_iam_policy_document.screens_bucket[0].json

  depends_on = [aws_s3_bucket_public_access_block.screens]
}

# --- CloudFront ---

data "aws_cloudfront_cache_policy" "disabled" {
  name = "Managed-CachingDisabled"
}

# Host·쿠키·쿼리·헤더를 그대로 ALB 로 (Caddy 가 Host 로 나누고, BFF 세션 쿠키가 간다)
data "aws_cloudfront_origin_request_policy" "all_viewer" {
  name = "Managed-AllViewer"
}

# S3 객체의 Cache-Control 을 따른다(index.html no-cache = 매번 원본 확인, assets/ 1년).
# 최소 TTL 0 이라 no-cache 를 지키고, 배포 때 캐시 무효화가 필요 없다
resource "aws_cloudfront_cache_policy" "screens" {
  count = local.cdn ? 1 : 0

  name        = "${var.name}-screens"
  min_ttl     = 0
  default_ttl = 0
  max_ttl     = 31536000

  parameters_in_cache_key_and_forwarded_to_origin {
    enable_accept_encoding_gzip   = true
    enable_accept_encoding_brotli = true
    cookies_config {
      cookie_behavior = "none"
    }
    headers_config {
      header_behavior = "none"
    }
    query_strings_config {
      query_string_behavior = "none"
    }
  }
}

# SPA 새로 고침(/orders/1): 마지막 경로 조각에 점이 없으면 index.html. S3 기본 동작에만 붙인다
# (배포 전체의 사용자 지정 오류 응답은 API 의 404 까지 화면으로 바꾸므로 쓰지 않는다, ADR 0037·0039)
resource "aws_cloudfront_function" "spa" {
  count = local.cdn ? 1 : 0

  name    = "${var.name}-spa-index"
  runtime = "cloudfront-js-2.0"
  comment = "SPA fallback: paths without a file extension -> /index.html"
  publish = true
  code    = file("${path.module}/spa-index.js")
}

# CloudFront 가 ALB 에 붙이는 비밀 헤더 값. alb_cloudfront_only 이면 ALB 가 이 값이 있을 때만 전달한다
resource "random_password" "origin_verify" {
  count = local.cdn ? 1 : 0

  length  = 40
  special = false
}

resource "aws_cloudfront_distribution" "screen" {
  for_each = local.screen_domains

  enabled         = true
  comment         = "${var.name} ${each.key}"
  aliases         = [each.value]
  http_version    = "http2and3"
  is_ipv6_enabled = true
  # 한국·일본 등 아시아 포함
  price_class = "PriceClass_200"

  origin {
    origin_id   = "alb"
    domain_name = aws_lb.this.dns_name

    custom_header {
      name  = local.origin_verify_header
      value = random_password.origin_verify[0].result
    }

    # Host 를 넘기므로 CloudFront 는 그 Host 로 ALB 인증서(certificate_arn)를 확인한다. 세 도메인을 덮어야 한다
    custom_origin_config {
      http_port              = 80
      https_port             = 443
      origin_protocol_policy = "https-only"
      origin_ssl_protocols   = ["TLSv1.2"]
    }
  }

  dynamic "origin" {
    for_each = contains(var.s3_screens, each.key) ? [each.key] : []
    content {
      origin_id                = "s3"
      domain_name              = aws_s3_bucket.screens[0].bucket_regional_domain_name
      origin_path              = "/${origin.value}"
      origin_access_control_id = aws_cloudfront_origin_access_control.screens[0].id
    }
  }

  # 기본: S3 로 옮긴 화면이면 S3, 아니면 ALB(→ Caddy → nginx 화면 컨테이너)
  dynamic "default_cache_behavior" {
    for_each = contains(var.s3_screens, each.key) ? [1] : []
    content {
      target_origin_id       = "s3"
      viewer_protocol_policy = "redirect-to-https"
      allowed_methods        = ["GET", "HEAD", "OPTIONS"]
      cached_methods         = ["GET", "HEAD"]
      cache_policy_id        = aws_cloudfront_cache_policy.screens[0].id
      compress               = true

      function_association {
        event_type   = "viewer-request"
        function_arn = aws_cloudfront_function.spa[0].arn
      }
    }
  }

  dynamic "default_cache_behavior" {
    for_each = contains(var.s3_screens, each.key) ? [] : [1]
    content {
      target_origin_id         = "alb"
      viewer_protocol_policy   = "redirect-to-https"
      allowed_methods          = ["GET", "HEAD", "OPTIONS", "PUT", "POST", "PATCH", "DELETE"]
      cached_methods           = ["GET", "HEAD"]
      cache_policy_id          = data.aws_cloudfront_cache_policy.disabled.id
      origin_request_policy_id = data.aws_cloudfront_origin_request_policy.all_viewer.id
      compress                 = true
    }
  }

  # Gateway(web·admin)·SAS(auth) 경로는 늘 ALB. 캐시하지 않고 그대로 넘긴다
  dynamic "ordered_cache_behavior" {
    for_each = local.alb_paths[each.key]
    content {
      path_pattern             = ordered_cache_behavior.value
      target_origin_id         = "alb"
      viewer_protocol_policy   = "redirect-to-https"
      allowed_methods          = ["GET", "HEAD", "OPTIONS", "PUT", "POST", "PATCH", "DELETE"]
      cached_methods           = ["GET", "HEAD"]
      cache_policy_id          = data.aws_cloudfront_cache_policy.disabled.id
      origin_request_policy_id = data.aws_cloudfront_origin_request_policy.all_viewer.id
      compress                 = true
    }
  }

  viewer_certificate {
    acm_certificate_arn      = var.cloudfront_certificate_arn
    ssl_support_method       = "sni-only"
    minimum_protocol_version = "TLSv1.2_2021"
  }

  restrictions {
    geo_restriction {
      restriction_type = "none"
    }
  }
}

# s3_screens 는 CloudFront 를 만들 때만 의미가 있다
check "s3_screens_need_cdn" {
  assert {
    condition     = local.cdn || length(var.s3_screens) == 0
    error_message = "s3_screens 를 쓰려면 domain·admin_domain·auth_domain, certificate_arn, cloudfront_certificate_arn 이 모두 있어야 한다."
  }
}
