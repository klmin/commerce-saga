# CloudFront 배포 하나 → (화면 정적 파일: S3, 서버 경로: ALB) (ADR 0039, 배포 하나·한꺼번에는 ADR 0042)
#
# 호스트 방식(도메인 셋) + ALB 인증서 + CloudFront 인증서(us-east-1)가 모두 있을 때만 만든다(local.cdn).
# 도메인 셋을 배포 하나에 둔다. 기본 동작은 screens_on_s3 면 S3(Function 이 Host 로 화면 폴더를 고른다), 아니면 ALB(→ Caddy → nginx).
# 서버 경로(Gateway ∪ SAS)는 늘 ALB 다. 어느 도메인의 요청인지는 ALB 뒤(Caddy)가 Host 로 나눈다.
# 경로 목록은 infra/caddy/Caddyfile.host 의 @scg·@sas 와 같게 둔다(한쪽을 고치면 다른 쪽도)

locals {
  cdn = local.host_mode && var.certificate_arn != "" && var.cloudfront_certificate_arn != ""

  # 도메인 → 버킷의 화면 폴더 (spa-index.js 의 FOLDERS)
  screen_folders = local.cdn ? {
    (lower(var.domain))       = "web"
    (lower(var.admin_domain)) = "admin"
    (lower(var.auth_domain))  = "auth"
  } : {}

  # ALB 로 보낼 경로 (Caddyfile.host @scg / @sas). 배포 하나라 세 도메인에 같다.
  # 다른 도메인의 서버 경로(예: web 도메인의 /csrf)도 ALB 로 가고 뒤가 그 도메인 규칙으로 답한다. 화면 라우트와 겹치는 것은 없다
  scg_paths = ["/api/*", "/oauth2/authorization/*", "/login/oauth2/code/*", "/logout"]
  sas_paths = ["/oauth2/*", "/.well-known/*", "/userinfo", "/connect/logout", "/login", "/signup", "/csrf", "/sessions", "/sessions/*"]
  alb_paths = distinct(concat(local.scg_paths, local.sas_paths))

  origin_verify_header = "X-Origin-Verify"
}

data "aws_caller_identity" "current" {}

# --- S3: 비공개 버킷 하나, 화면마다 폴더(web/·admin/·auth/). CloudFront(OAC)만 읽는다 ---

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

# 이 배포만 읽는다. ListBucket 이 있어야 없는 파일이 403 이 아니라 404 다(nginx 와 같게)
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
      values   = [aws_cloudfront_distribution.screens[0].arn]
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
      values   = [aws_cloudfront_distribution.screens[0].arn]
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

# Host·쿠키·쿼리·헤더를 그대로 ALB 로 (뒤가 Host 로 나누고, BFF 세션 쿠키가 간다)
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

# S3 기본 동작의 viewer request: Host 로 화면 폴더, SPA 새로 고침(/orders/1)은 그 화면의 index.html (spa-index.js).
# 배포 전체의 사용자 지정 오류 응답은 API 의 404 까지 화면으로 바꾸므로 쓰지 않는다 (ADR 0037·0039)
resource "aws_cloudfront_function" "spa" {
  count = local.cdn ? 1 : 0

  name    = "${var.name}-spa-index"
  runtime = "cloudfront-js-2.0"
  comment = "Host -> screen folder, paths without a file extension -> index.html"
  publish = true
  code    = "var FOLDERS = ${jsonencode(local.screen_folders)};\n${file("${path.module}/spa-index.js")}"
}

# CloudFront 가 ALB 에 붙이는 비밀 헤더 값. alb_cloudfront_only 이면 ALB 가 이 값이 있을 때만 전달한다
resource "random_password" "origin_verify" {
  count = local.cdn ? 1 : 0

  length  = 40
  special = false
}

resource "aws_cloudfront_distribution" "screens" {
  count = local.cdn ? 1 : 0

  enabled         = true
  comment         = var.name
  aliases         = keys(local.screen_folders)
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

  # 화면 폴더는 Function 이 경로 앞에 붙이므로 origin_path 는 두지 않는다
  origin {
    origin_id                = "s3"
    domain_name              = aws_s3_bucket.screens[0].bucket_regional_domain_name
    origin_access_control_id = aws_cloudfront_origin_access_control.screens[0].id
  }

  # 기본: screens_on_s3 면 S3, 아니면 ALB(→ Caddy → nginx 화면 컨테이너)
  dynamic "default_cache_behavior" {
    for_each = var.screens_on_s3 ? [1] : []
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
    for_each = var.screens_on_s3 ? [] : [1]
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

  # 서버 경로(Gateway ∪ SAS)는 늘 ALB. 캐시하지 않고 그대로 넘긴다
  dynamic "ordered_cache_behavior" {
    for_each = local.alb_paths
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

# screens_on_s3 는 CloudFront 를 만들 때만 의미가 있다
check "screens_on_s3_need_cdn" {
  assert {
    condition     = local.cdn || !var.screens_on_s3
    error_message = "screens_on_s3 를 쓰려면 domain·admin_domain·auth_domain, certificate_arn, cloudfront_certificate_arn 이 모두 있어야 한다."
  }
}
