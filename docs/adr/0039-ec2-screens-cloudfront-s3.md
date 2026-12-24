# ADR 0039. EC2 의 화면 정적 파일을 CloudFront → S3 로

- 상태: 채택 (2026-12-24, 제안 2026-12-12), 일부는 [ADR 0042](0042-ec2-edge-single-cloudfront-no-caddy.md) 가 대체. 실제 AWS 적용·확인은 2026-12-22([PROGRESS 4-9절](../PROGRESS.md))
  - 그대로: 3절 비공개 버킷 + OAC, 4절 release 이미지에서 꺼내 올리기, 5절 ALB 는 CloudFront 를 거친 요청만
  - 대체: 1절 "화면 하나씩"·2절 "도메인마다 배포 하나" → 배포 하나 + 셋 한꺼번에, 5절 헬스체크 `/healthz` → 각 앱의 헬스체크, 6절 화면 컨테이너는 EC2 에서 뺌
- 날짜: 2026-12-12
- 잇는 것: [ADR 0037](0037-ec2-host-mode.md) "다음 단계", [인증 재구성 설계](../auth-sas-bff-design.md) 7절 표 "S3 + CloudFront 는 나중 선택지"

## 배경

EC2 는 ADR 0037 로 호스트 방식이 됐다(`app.<도메인>`·`admin.<도메인>`·`auth.<도메인>`). 요청은 모두 한 길로 간다.

```
브라우저 → CloudFront(손으로 만든 배포 하나) → ALB → EC2 Caddy ─┬→ web·admin·auth (nginx 컨테이너, 정적 파일)
                                                              ├→ gateway (/api/*, 로그인 콜백, /logout)
                                                              └→ auth-service (SAS 경로)
```

- 화면 파일(JS·CSS·`index.html`)도 EC2 한 대를 지난다. 배포·인스턴스 장애·디스크 가득 참이면 화면도 안 뜨고, 바뀌지 않는 파일을 매번 서버가 낸다
- CloudFront 는 Terraform 밖에서 손으로 만들어 두었다(`deploy/ec2/README.md` "앞에 CloudFront 를 두면"). 설정이 저장소에 없고, ALB 는 CloudFront 를 거치지 않은 요청도 받는다
- 화면 이미지는 nginx 가 `BASE_PATH` 로 `<base href>` 만 바꾼다. 호스트 방식은 `/` 라 **빌드 결과(`dist`)를 그대로 S3 에 올리면 된다**

## 결정

### 1. 범위: EC2 만, 화면 하나씩 (web → admin → auth)

| 환경 | 화면 정적 파일 |
|---|---|
| 로컬·개발 서버(compose) | nginx 컨테이너 그대로 |
| EKS | nginx Deployment 그대로(Envoy Gateway 가 같은 클러스터 안에서 나눈다. 따로 결정) |
| **EC2** | **CloudFront → S3** (이 ADR) |

Terraform 변수 `s3_screens`(기본 `[]`)에 넣은 화면만 S3 로 낸다. `["web"]` → `["web","admin"]` → `["web","admin","auth"]` 로 한 번에 하나씩 옮기고,
빼면 예전 길(ALB → Caddy → nginx)로 돌아간다. auth 는 SAS 경로가 같은 도메인에 섞여 있어 마지막이다.

### 2. CloudFront 를 Terraform 으로, 도메인마다 배포 하나

손으로 만든 배포를 Terraform 으로 옮긴다(`deploy/ec2/terraform/cdn.tf`). 도메인마다 기본 대상이 다르므로 **배포를 화면마다 하나씩**(`for_each`) 둔다.
배포는 쓴 만큼만 내므로 셋이어도 비용은 같다.

| 동작(behavior) | web·admin 도메인 | auth 도메인 | 캐시 |
|---|---|---|---|
| 기본 `*` | S3 `<화면>/` | S3 `auth/` | `index.html` no-cache, `/assets/*` 1년 (S3 객체의 `Cache-Control` 을 따른다) |
| Gateway: `/api/*`·`/oauth2/authorization/*`·`/login/oauth2/code/*`·`/logout` | ALB | - | 캐시 안 함, 원본 요청 정책 AllViewer(Host·쿠키·쿼리 그대로) |
| SAS: `/oauth2/*`·`/.well-known/*`·`/userinfo`·`/connect/logout`·`/login`·`/signup`·`/csrf`·`/sessions*` | - | ALB | 캐시 안 함, AllViewer |

- 경로 목록은 `Caddyfile.host` 의 `@scg`·`@sas` 와 같다. 한쪽을 고치면 다른 쪽도 고친다(Terraform 주석·Caddyfile 주석에 서로 적는다)
- `s3_screens` 에 없는 화면 도메인은 기본 동작도 ALB 다(지금과 같은 길)
- 인증서는 CloudFront 용으로 **us-east-1 의 ACM**(`cloudfront_certificate_arn`)이 따로 필요하다. ALB 용 서울 인증서(`certificate_arn`)는 그대로
- 같은 출처를 지키므로 BFF 세션 쿠키·CSRF·CORS 는 바뀌지 않는다

### 3. S3 는 비공개 버킷 하나, OAC 로만 읽는다

- 버킷 하나에 화면마다 앞 경로(`web/`·`admin/`·`auth/`). 퍼블릭 액세스 차단, 버킷 정책은 이 배포들의 OAC(`aws:SourceArn`)만 `s3:GetObject`
- 정적 웹사이트 호스팅은 켜지 않는다(공개 엔드포인트가 생긴다)
- SPA 새로 고침(`/orders/1`)은 S3 기본 동작에만 붙인 **CloudFront Function**(viewer request)이 확장자 없는 경로를 `/index.html` 로 바꾼다.
  배포 전체의 사용자 지정 오류 응답(403·404 → `index.html`)은 API 의 404 까지 화면으로 바꾸므로 쓰지 않는다(ADR 0037)
- 없는 자산(`/assets/없는것.js`)은 404 그대로(nginx 와 같다)

### 4. 올리는 파일은 release 이미지에서 꺼낸다

다시 빌드하지 않고 **release 가 GHCR 에 올린 그 이미지**(`release-tags.yaml` 의 태그)에서 `/usr/share/nginx/html` 을 꺼내 올린다.
EKS·compose 가 도는 파일과 바이트까지 같고, 롤백(옛 release 커밋으로 deploy-ec2 다시 실행)도 그대로 된다.

deploy-ec2 워크플로에 단계를 하나 더한다(서버 배포 뒤):

1. 세 화면 모두 이미지에서 `dist` 를 꺼낸다(`docker create` + `docker cp`). S3 에서 낼지는 `s3_screens` 가 정하고, 파일은 늘 올려 두어 넣는 순간 있게 한다
2. `assets/` 를 먼저 올린다(`Cache-Control: public, max-age=31536000, immutable`). **지우지 않는다**: 옛 `index.html` 을 들고 있는 브라우저가 옛 자산을 받을 수 있게
3. 그 밖(`index.html`·파비콘 등)을 `Cache-Control: no-cache` 로 마지막에 올린다. 새 `index.html` 이 보이는 순간 새 자산은 이미 있다
4. 캐시 무효화는 하지 않는다. CloudFront 캐시 정책의 최소 TTL 을 0 으로 두어 `no-cache` 파일은 매번 원본에 확인(조건부 요청)한다

배포 역할(GitHub OIDC)에 이 버킷의 `s3:PutObject`·`s3:ListBucket` 만 더한다. EC2 인스턴스 역할에는 주지 않는다.

### 5. ALB 는 CloudFront 를 거친 요청만 받는다

화면이 CloudFront 에 있는데 ALB 를 직접 부를 수 있으면 우회 길이 남는다.

- ALB 보안 그룹의 들어오는 대역을 AWS 관리형 접두사 목록 `com.amazonaws.global.cloudfront.origin-facing` 으로 좁힌다(`alb_cloudfront_only = true` 일 때. DNS 를 옮긴 뒤 켠다)
- 그래도 남의 CloudFront 는 들어올 수 있으므로, 우리 배포가 원본 요청에 붙이는 비밀 헤더(`X-Origin-Verify`, Terraform 이 만드는 무작위 값)가 있을 때만 전달하고
  없으면 ALB 리스너 기본 동작이 403 을 낸다. 값은 Terraform 상태와 CloudFront 설정에만 있고 Caddy·앱은 모른다
- ALB 헬스체크는 Caddy 가 직접 200 을 내는 `/healthz`(Caddyfile 에 새로 둔다)로 바꾼다. 지금은 `/` → web nginx 라 web 을 S3 로 옮기면 화면이 아닌 것을 본다

### 6. EC2 에서 화면 컨테이너는 남긴다

S3 로 옮긴 화면의 nginx 컨테이너도 당분간 띄운다(작다, 약 10MB 메모리). `s3_screens` 에서 빼기만 하면 바로 예전 길로 돌아가게.
세 화면을 모두 옮기고 한동안 문제없으면 따로 정리한다(compose 프로필로 끄기).

## 바꾸는 배포의 영향

- CloudFront 를 Terraform 으로 새로 만들고 DNS(CNAME)를 새 배포로 옮긴다. 옮기는 동안 두 배포가 같이 받으므로 끊기지 않는다.
  손으로 만든 배포는 대체 도메인(CNAME)을 먼저 지워야 새 배포에 같은 도메인을 넣을 수 있다(CloudFront 는 같은 대체 도메인을 두 배포에 두지 않는다).
  순서: 예전 배포에서 도메인 빼기 → `terraform apply` → DNS 변경. 빼고 넣는 사이(수 분) 그 도메인이 안 될 수 있다
- 로그인·세션·issuer 는 바뀌지 않는다(도메인이 같다). 다시 로그인하지 않는다
- 화면 배포가 서버 롤링과 따로 된다. 같은 release 안에서 API 가 먼저, 화면이 나중에 바뀐다(지금도 서비스마다 롤링이라 같다)

## 고려한 다른 안

- **배포 하나 + CloudFront Function 으로 Host 마다 원본 고르기**(`cf.updateRequestOrigin`): 배포는 하나지만 경로 규칙이 함수 코드로 들어가 Terraform 에서 안 보이고, 도메인마다 다른 동작을 한 배포에 섞어야 한다
- **deploy-ec2 에서 다시 빌드**: Node·pnpm 이 배포 잡에 들고, EKS 와 다른 파일이 나갈 수 있다. 롤백도 그 커밋을 다시 빌드해야 한다
- **release 커밋마다 앞 경로(`web/<sha>/`)를 두고 원본 경로를 바꾸기**: 롤백은 쉽지만 배포마다 CloudFront 설정 변경(전파 수 분)이 필요하다. 자산을 지우지 않으면 같은 이점이 대부분 남는다
- **S3 정적 웹사이트 엔드포인트**: SPA fallback 은 쉽지만 버킷이 공개되고 OAC 를 못 쓴다
- **EKS 도 S3 로**: EKS 는 클러스터 안에서 끝나는 구성을 보여 주는 자리라 그대로 둔다

## 남는 한계

- 자산을 지우지 않아 버킷이 조금씩 커진다(release 하나에 수 MB). 필요하면 S3 수명 주기로 오래된 `assets/` 를 정리한다
- API·로그인은 여전히 EC2 한 대(ADR 0037 의 SPOF)다. 화면은 떠도 "잠시 후 다시"가 보인다
- EKS·로컬과 화면 내는 길이 다르다. 경로 목록은 Caddyfile 과 Terraform 두 곳에 있다

## 구현 메모

- 25-1 Terraform(`deploy/ec2/terraform/cdn.tf`): 버킷·OAC·도메인마다 배포·SPA 함수(`spa-index.js`)·배포 역할의 업로드 권한, ALB 잠금(`alb_cloudfront_only`), 헬스체크 `/healthz`(Caddyfile 두 벌에 추가).
  설정 조합은 `terraform test`(mock 공급자, CI `terraform`)로 확인한다. `s3_screens` 는 25-2(deploy-ec2 업로드) 전까지 비워 둔다
- 사용자 IP: CloudFront 를 거치면 `X-Forwarded-For` 가 `사용자, CloudFront 원본 주소, ALB` 가 되어, Gateway·auth-service 가 CloudFront 주소를 클라이언트로 봤다
  (비로그인 rate limit·로그인 잠금을 여러 사용자가 나눠 씀). CloudFront 원본 주소 목록(관리형 접두사 목록)을 사이트 설정 `CDN_TRUSTED_PROXIES` 로 넘겨 둘의 믿는 프록시에 더한다.
  CloudFront 는 사용자 주소를 붙인 뒤 넘기므로 그 왼쪽(브라우저가 넣은 값)까지는 믿지 않는다
- 25-2 업로드(`deploy/ec2/upload-screens.sh`, deploy-ec2 의 "화면 파일 S3 에 올리기"): 저장소 변수 `SCREENS_BUCKET` 이 있으면 서버 배포 뒤 세 화면을 올린다.
  GHCR 이미지는 공개라 로그인 없이 받는다. 이미지의 `index.html` 이 `<base href="/">`(호스트 방식)인지 확인하고, nginx 기본 이미지의 `50x.html` 은 올리지 않는다
- 25-3 확인 도구: CI `ec2-screens` 가 업로드 스크립트를 RustFS(S3 호환)에 실제로 돌려(release/eks 의 화면 이미지) Cache-Control·Content-Type·옛 자산 남김을 보고,
  SPA 함수는 `node --test` 로 본다. 전환한 도메인은 `deploy/ec2/check-cdn.sh` 로 확인한다(S3 응답은 `Server: AmazonS3`·`x-amz-request-id` 로 가린다)
