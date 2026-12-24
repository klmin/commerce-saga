# ADR 0042. EC2 앞단을 줄인다: CloudFront 하나 + ALB 가 Gateway·auth-service 로 바로, Caddy 는 뺀다

- 상태: 채택 (2026-12-24, 제안 2026-12-14). 42-1·42-2 를 실제 AWS 에 콘솔로 적용하고 `check-cdn.sh` 로 세 도메인을 확인함(2026-12-22, [PROGRESS 4-9절](../PROGRESS.md)). 4절의 "Gateway·auth-service 는 다시 만들고"는 [ADR 0046](0046-ec2-edge-rolling-port-pair.md) 이 대체
- 날짜: 2026-12-14
- 대체: [ADR 0039](0039-ec2-screens-cloudfront-s3.md) 2절 "도메인마다 배포 하나"·1절 "화면 하나씩", [ADR 0037](0037-ec2-host-mode.md) 2절 "EC2 는 Caddy 를 남긴다"
- 잇는 것: [PROGRESS 4-8절](../PROGRESS.md) "서브도메인 고정 + EC2 Caddy 제거"(2026-12-09 처음 기록, ADR 0037 이 뒤집었던 것)

## 배경

ADR 0039 의 코드(후속 25-1~25-3)는 머지됐지만 아직 적용하지 않았다(`s3_screens = []`). 적용하면 EC2 의 길은 이렇게 된다.

```
브라우저 → CloudFront ×3 (도메인마다) ─┬→ S3 (화면 파일)
                                     └→ ALB → EC2 Caddy ─┬→ gateway      (app.·admin. 의 /api/* 등)
                                                         └→ auth-service (auth. 의 SAS 경로)
```

- 화면이 S3 로 가면 백엔드 입구는 둘뿐이다: 화면 도메인(`app.`·`admin.`)은 모두 SCG, 인증 도메인(`auth.`)은 모두 auth-service.
  Caddy 에 남는 일은 그 둘을 Host 로 나누는 것과 한 서버 안 컨테이너 롤링이다
- CloudFront 셋은 도메인마다 기본 대상(S3 의 `web/`·`admin/`·`auth/`)이 달라서였다. 기본 대상은 경로를 고치는 Function 으로도 고를 수 있다
- Caddy 를 남긴 이유(ADR 0037)는 무중단 롤링이었다. EC2 는 한 대짜리 시연 환경이고, 여러 대·무중단은 EKS 가 맡는다(4-8절 "배포 방식 확장": 하지 않음).
  **EC2 에서는 Gateway·auth-service 가 배포 때 잠깐(약 1분) 끊기는 것을 받아들인다** (사용자 결정 2026-12-14)

## 결정

### 1. CloudFront 는 배포 하나, 도메인 셋

```
브라우저 → CloudFront ×1 (app.·admin.·auth.) ─┬→ S3 (기본 *, Host 로 화면 폴더)
                                             └→ ALB ─┬→ gateway:8000      (Host app.·admin. + SCG 경로)
                                                     └→ auth-service:8086 (Host auth.  + SAS 경로)
```

| 동작(behavior) | 대상 | 캐시·전달 |
|---|---|---|
| 기본 `*` | S3 (버킷 하나, `origin_path` 없음) | 지금과 같다: `index.html` no-cache, `/assets/*` 1년(객체의 `Cache-Control`) |
| 서버 경로 = SCG 경로 ∪ SAS 경로: `/api/*`·`/oauth2/*`(SCG 의 `/oauth2/authorization/*` 포함)·`/login/oauth2/code/*`·`/logout`·`/.well-known/*`·`/userinfo`·`/connect/logout`·`/login`·`/signup`·`/csrf`·`/sessions`·`/sessions/*` | ALB | 캐시 안 함, 원본 요청 정책 AllViewer + 아래 3절의 헤더 지우기 |

- **기본 동작의 Function**(`spa-index.js`, viewer request)이 Host 로 화면 폴더를 붙인다: `admin.<도메인>` → `/admin/…`, `auth.<도메인>` → `/auth/…`, 그 밖 → `/web/…`.
  확장자 없는 경로는 지금처럼 그 화면의 `index.html`. 도메인→폴더 표는 Terraform 이 함수 코드에 넣는다(`templatefile`).
  viewer request 에서 바꾼 경로가 캐시 키가 되므로 세 화면의 `/index.html` 은 따로 캐시된다
- 서버 경로는 세 도메인에 같다. 다른 도메인의 서버 경로(예: `app.` 의 `/csrf`)도 ALB 로 가고 ALB 가 404 를 낸다(2절).
  화면 라우트(web `orders`·`products`…, admin `products`·`coupons`, auth `/signin`·`/register`·`/devices`)와 겹치는 것은 없다
- **화면은 한 번에 셋 다 옮긴다.** 기본 대상이 하나라 하나씩(`s3_screens` 목록)은 없앤다. 변수는 `screens_on_s3`(bool, 기본 false):
  false 면 기본 동작이 ALB(→ Caddy → nginx, 42-1 동안만), true 면 S3. 셋은 같은 release 에서 나오고 25-2 가 늘 셋 다 올려 둔다
- 인증서는 지금처럼 us-east-1 ACM 하나(`cloudfront_certificate_arn`)가 세 도메인을 덮는다. 배포 하나라 무효화·로그·설정 확인도 한 곳이다

### 2. ALB 가 Host + 경로로 Gateway·auth-service 에 바로 보낸다

- 대상 그룹 둘: `gateway`(EC2 :8000), `auth-service`(EC2 :8086). 헬스체크는 각 앱의 `/actuator/health`(대상 포트로 직접, ALB → EC2 안쪽에서만)
- 리스너 규칙 = Caddyfile 의 `@scg`·`@sas` 를 옮긴 것:
  - Host `app.`·`admin.` + SCG 경로 → `gateway`
  - Host `auth.` + SAS 경로 → `auth-service`
  - 잠갔으면(`alb_cloudfront_only`) 모든 규칙에 비밀 헤더(`X-Origin-Verify`) 조건도. 규칙 하나의 조건 값은 5개까지라 Terraform 이 경로를 묶어 규칙 여럿으로 나눈다
  - 기본 동작: 잠갔으면 403, 아니면 404(fixed response). 목록에 없는 경로(`/actuator/*` 등)는 Gateway·auth-service 에 닿지 않는다(지금 Caddy 와 같다)
- **경로 목록은 Terraform 한 곳**(`locals` 의 `scg_paths`·`sas_paths`)에서 CloudFront 동작과 ALB 규칙이 같이 쓴다. 로컬 compose 의 `Caddyfile.host` 와는 주석으로 서로 가리킨다(지금과 같다)
- EC2 보안 그룹은 ALB 보안 그룹에서 오는 8000·8086 만 받는다(80 은 닫는다). compose 는 이 둘만 호스트 포트를 연다

### 3. Caddy 가 하던 앞단 헤더 정리를 CloudFront 로

Caddy 는 브라우저가 보낸 `X-Forwarded-Prefix`·`X-Forwarded-Host` 를 지우고 `X-Forwarded-For·Proto` 는 믿는 앞단 것만 썼다(설계 문서 7-3).
Caddy 가 빠지면 Gateway·auth-service 앞은 ALB 다. ALB 는 `X-Forwarded-For`(덧붙임)·`Proto`·`Port` 는 자기 값으로 쓰지만 `X-Forwarded-Host`·`Prefix` 는 그대로 넘긴다.

- **서버 경로 동작에 CloudFront Function(viewer request)을 붙여 `X-Forwarded-Host`·`X-Forwarded-Prefix` 를 지운다.**
  남겨 두면 Gateway(믿는 프록시 = ALB 가 붙인 것으로 보고 받아들인다)는 로그인 콜백·리다이렉트 주소를, auth-service(`forwarded.strategy=framework`, `use-prefix`)는 issuer·리다이렉트·쿠키 경로를
  브라우저가 고른 값으로 만든다(open redirect, P0)
- 한 겹 더: EC2 의 auth-service 는 `use-prefix` 를 끈다(호스트 방식이라 앞 경로가 없다). 경로 방식이 쓰는 compose·개발 서버는 그대로 켠다
- 믿는 프록시(`GATEWAY_TRUSTED_PROXIES`·`AUTH_TRUSTED_PROXIES`)는 바꾸지 않는다. 지금도 VPC(`10.0.0.0/8`) + CloudFront 원본 대역(`CDN_TRUSTED_PROXIES`)이 들어 있어,
  Caddy 한 겹이 빠져도 `X-Forwarded-For` 를 오른쪽부터 건너뛴 첫 주소가 그대로 사용자 IP 다(ADR 0032·0039 구현 메모)
- `deploy/ec2/check-cdn.sh` 에 위조 헤더(`X-Forwarded-Host: evil.example`)를 보내 로그인 리다이렉트·issuer 가 바뀌지 않는지 확인을 더한다

### 4. 배포: Gateway·auth-service 는 다시 만들고, 안쪽 서비스는 롤링 그대로

> 2026-12-24: Gateway·auth-service 도 롤링으로 바뀌었다([ADR 0046](0046-ec2-edge-rolling-port-pair.md)). 아래는 결정할 때의 내용이다.

- Gateway·auth-service 는 호스트 포트를 쓰므로 두 개를 같이 띄울 수 없다. `deploy.sh` 는 이 둘을 **멈추고 다시 만든다**(graceful shutdown 40초 안에 처리 중 요청을 끝낸다)
- 끊기는 시간 ≈ 앱 시작(수십 초) + ALB 가 healthy 로 보기까지. 헬스체크를 간격 5초·healthy 2번으로 줄여 약 1분 안쪽으로 둔다. 그동안 화면(S3)은 뜨고 API·로그인만 5xx 다
- order·product 등 안쪽 서비스는 Gateway·서비스가 Docker DNS 로 붙으므로 **지금의 `rollout`(하나 더 띄우고 옛 것 내리기)을 그대로 쓴다**(`UpstreamAddressFailoverTest`)
- 이미지 태그·설정이 바뀐 서비스만 건드리는 것은 그대로라, Gateway·auth-service 가 바뀐 release 에서만 끊긴다

### 5. EC2 는 도메인 + CloudFront 가 필수, Caddy·화면 nginx 는 EC2 에서 뺀다

- EC2 compose(`docker-compose.ec2.yml`)에서 `caddy`·`web`·`admin`·`auth` 를 띄우지 않는다(profile). 로컬·개발 서버 compose 의 Caddy(호스트·경로 방식)는 그대로다
- 그래서 EC2 는 호스트 방식 + CloudFront + `screens_on_s3 = true` + ALB 잠금(`alb_cloudfront_only = true`, 3절)일 때만 성립한다. 도메인 없는 EC2(경로 방식)는 더 지원하지 않는다(경로 방식은 compose 개발 서버용, ADR 0037 1절 표)
- 이 조건은 **plan 을 멈추는 검증**으로 강제한다: Gateway·auth-service 대상 그룹(또는 리스너 규칙)의 `lifecycle { precondition }`. 지금 쓰는 Terraform `check` 블록은 경고만 내고 apply 를 계속하므로(공식 문서: "without blocking Terraform operations") 여기에는 쓰지 않는다.
  `terraform test` 에 조건마다 빠진 경우를 `expect_failures` 로 둔다
- `CADDY_*` 사이트 설정·`/healthz`·`CADDY_MODE` 는 EC2 에서 쓰지 않게 된다(Caddyfile 의 `/healthz` 는 로컬에 남겨도 해가 없다)

## 단계

| 단계 | 내용 | 적용 |
|---|---|---|
| 42-1 | CloudFront 배포 하나(1절): `cdn.tf` 의 `for_each` → 하나, 도메인 셋, `spa-index.js` 에 Host → 폴더, `s3_screens` → `screens_on_s3`, `terraform test`·`node --test` 고침. **Caddy 는 그대로**(ALB → Caddy) | 후속 25 의 전환 대신 이것을 apply. 이 단계만으로 화면은 S3 |
| 42-2 | Caddy 빼기(2~5절): ALB 대상 그룹 둘·규칙, 보안 그룹, 헤더 지우는 Function, EC2 compose·`deploy.sh`, auth-service `use-prefix` 끄기, `check-cdn.sh`, 문서 | 42-1 을 적용해 화면이 S3 에서 도는 것을 본 뒤 apply + 배포 |

42-1 을 먼저 적용하므로 손으로 만든 배포에서 옮기는 일(대체 도메인 빼기 → apply → DNS)은 한 번뿐이다. 42-2 는 CloudFront 배포를 다시 만들지 않는다(동작에 Function 만 붙는다).

## 바꾸는 배포의 영향

- 42-1: 손으로 만든 배포 → Terraform 배포 하나(`deploy/ec2/README.md` "손으로 만든 CloudFront 에서 옮기기", 수 분 그 도메인이 안 될 수 있다). 도메인·issuer·쿠키는 그대로라 다시 로그인하지 않는다
- 42-2: ALB 대상이 Caddy(:80) → Gateway·auth-service 로 바뀌는 순간(규칙 교체, 수 초) 요청이 실패할 수 있다. Caddy·화면 컨테이너를 내린다. 세션(Redis)·토큰은 그대로다
- 이후 배포: Gateway·auth-service 가 바뀌면 그때마다 약 1분 API·로그인이 안 된다

## 고려한 다른 안

- **ADR 0039 그대로(배포 셋 + Caddy)**: 화면을 하나씩 옮길 수 있고 코드도 있다. 대신 배포 셋에 같은 서버 경로·원본을 따로 두고, 백엔드 입구 둘을 나누는 일이 CloudFront·ALB·Caddy 세 곳에 걸친다
- **배포 둘(`app.`·`admin.` 하나, `auth.` 하나)**: 서버 경로가 섞이지 않지만, 하나와 견주어 얻는 것은 404 경로 몇 개뿐이다
- **배포 하나 + Function 으로 원본 고르기**(ADR 0039 에서 버린 안): 원본을 바꾸는 규칙이 함수 코드에 숨는다. 여기서는 원본이 동작(경로)으로 정해지고 Function 은 S3 안의 폴더만 고른다
- **Caddy 를 빼고 ALB 로 롤링**(포트 두 개를 번갈아 등록·해제): 무중단이지만 배포가 AWS API 에 묶이고 로컬과 갈라진다(ADR 0037 이 버린 이유). EC2 에서 무중단은 목표가 아니다
- **ALB 규칙을 Host 만으로**: 규칙은 둘이면 되지만, 잠그기 전(`alb_cloudfront_only = false`)이나 CloudFront 설정 실수 때 `/actuator` 등이 밖에 열린다. 경로까지 본다

## 남는 한계

- Gateway·auth-service 가 바뀌는 배포마다 약 1분 API·로그인이 끊긴다. 화면은 뜨고 "잠시 후 다시"가 보인다
- 서버 경로 목록이 Terraform(EC2)·`Caddyfile.host`(로컬)·Envoy `HTTPRoute`(EKS) 세 곳에 있다(지금도 같다). 새 공개 경로를 더하면 셋 다 고친다
- EC2 에서 경로 방식은 없어진다. 도메인 없이 띄우려면 compose 개발 서버를 쓴다
- 헤더 지우기를 CloudFront 에 기대므로, ALB 를 잠그지 않은 채(`alb_cloudfront_only = false`) ALB 를 직접 부르면 위조 헤더가 닿는다. 그래서 42-2 는 잠금이 꺼져 있으면 plan 이 실패한다(5절 precondition). 잠금을 끄려면 Caddy 를 다시 두는 결정이 먼저다

## 구현 메모

- 42-1(`deploy/ec2/terraform/cdn.tf`): `aws_cloudfront_distribution.screens`(count, 도메인 셋을 `aliases` 에 소문자로), S3 원본 하나(`origin_path` 없음), 서버 경로 13개(`distinct(scg_paths ∪ sas_paths)`, `/oauth2/authorization/*` 와 `/oauth2/*` 둘 다 ALB).
  Function 코드는 `var FOLDERS = {도메인: 폴더};` + `spa-index.js` 로 Terraform 이 만든다(`jsonencode`, 키 정렬). 모르는 Host 는 Function 이 404 를 바로 낸다.
  확인: `terraform test`(배포 하나·도메인 셋·서버 경로 13개가 모두 ALB·Function 앞의 표·`screens_on_s3` 에 따라 기본 대상), `node --test deploy/ec2/tests/spa-index.test.mjs`(Host → 폴더, 대소문자, 모르는 Host 404)
- 25-1 을 `cloudfront_certificate_arn` 과 함께 이미 apply 한 환경은 옛 배포 셋 삭제와 새 배포 생성 사이에 순서가 없어 한 번의 apply 는 `CNAMEAlreadyExists` 로 실패할 수 있다.
  `-target` 으로 옛 배포를 먼저 지우고(그동안 도메인이 안 된다) 나머지를 apply 한 뒤 DNS 를 바꾼다(`deploy/ec2/README.md`). `moved` 로 하나를 살려도 다른 둘의 도메인을 옮기는 순서는 같은 문제라 두지 않는다
- 42-2: ALB 대상 그룹 `aws_lb_target_group.backend`(`gateway` :8000·`auth-service` :8086, 헬스체크 `/actuator/health` 5초 × 2번)와 규칙 `aws_lb_listener_rule.backend`.
  규칙은 `scg_paths`·`sas_paths` 를 `chunklist(경로, 5 - Host 수 - 잠금 헤더)` 로 나눠 다섯 개(gateway 2·auth-service 3), 우선순위 10부터. 리스너 기본은 403(잠금), 리스너 `https[0]` → `https` 는 `moved`.
  들어오는 대역이 CloudFront(443)뿐이라 80 리스너와 `alb_ingress_cidrs`(ALB 직접 허용 대역)는 지웠다. EC2 보안 그룹은 ALB 에서 오는 8000·8086 만(설명 문자열은 바꾸면 그룹을 다시 만들어야 해서 그대로).
  precondition 셋(도메인·인증서 = `local.cdn`, `screens_on_s3`, `alb_cloudfront_only`)은 대상 그룹에. 기본 동작은 늘 S3 가 되었다(`screens_on_s3` 는 확인하는 값).
  서버 경로 동작의 viewer request Function `strip-forwarded.js`. 사이트 설정에서 `CADDY_*`·`VPC_CIDR`·`*_BASE_PATH`·경로 방식 값을 뺐다.
  compose: `caddy`·`web`·`admin`·`auth` 는 profile `local-edge`(EC2 에서 안 띄움), Gateway·auth-service 만 호스트 포트·`stop_grace_period: 40s`, auth-service `SERVER_REQUEST_HEADER_FORWARDED_USEPREFIX=false`,
  Gateway 가 `connectors-init` 완료를 기다린다(로컬은 Caddy 가 기다려 `up --wait` 가 일회성 서비스의 종료를 실패로 보지 않았다).
  `deploy.sh`: 바뀐 서비스 판단(`outdated`)을 롤링·다시 만들기가 같이 쓰고, Gateway·auth-service 는 `up -d --no-deps --wait`, 끝에 옛 Caddy·화면 컨테이너를 `rm --stop --force`.
  `check-cdn.sh`(web·admin)는 위조한 `X-Forwarded-Host`·`Prefix` 로 로그인 시작 → 인가 → `/signin` 리다이렉트가 바뀌지 않는지 본다.
  옮기는 순서(`deploy/ec2/README.md`): 머지 전 `-target` 으로 CloudFront 에 Function 먼저 → 머지(deploy-ec2 가 Caddy 를 내림, 여기서부터 API 끊김) → 바로 `terraform apply`.
  확인: `terraform test`(규칙의 Host·경로가 Caddyfile.host 와 같고 조건 값 5개 이하, precondition 넷), `node --test`(헤더 지우기), CI `infra` 에 EC2 compose 조합(Caddy·화면 없음, 호스트 포트, use-prefix)
