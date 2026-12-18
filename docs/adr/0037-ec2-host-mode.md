# ADR 0037. EC2 도 화면마다 도메인(호스트 방식)으로, Caddy 는 남긴다

- 상태: 채택 (2026-12-11). 2절 "EC2 는 Caddy 를 남긴다"는 일부 대체 제안 → [ADR 0042](0042-ec2-edge-single-cloudfront-no-caddy.md) (EC2 에서 Caddy 를 빼고 ALB 가 Gateway·auth-service 로 바로, 배포 때 잠깐 끊김을 받아들임)
- 날짜: 2026-12-11
- 바꿈: [PROGRESS 4-8절](../PROGRESS.md) "서브도메인 고정 + EC2 Caddy 제거" (2026-12-09 기록, 도메인을 붙일 때 하기로 한 것)

## 배경

화면 3개(사용자·관리자·인증)를 나누는 방식이 두 가지다([인증 재구성 설계](../auth-sas-bff-design.md) 7절).

- **호스트 방식**: 화면마다 도메인(`<도메인>`·`admin.<도메인>`·`auth.<도메인>`), 경로는 같다
- **경로 방식**: 주소 하나에 `/`·`/admin/`·`/auth/`. 화면은 `BASE_PATH` 로 앞 경로를 알고, SAS 는 `X-Forwarded-Prefix: /auth` 로 자기 주소를 안다

로컬 compose 와 EKS 는 호스트 방식이고, EC2 는 도메인(`app.klmin.dev`) 하나에 경로 방식으로 떠 있다(CloudFront → ALB → EC2 의 Caddy).
4-8절은 도메인을 붙일 때 호스트 방식으로 바꾸면서 **EC2 의 Caddy 를 빼고** ALB 리스너 규칙·서비스별 타깃 그룹으로 나누고,
`deploy.sh` 롤링을 타깃 그룹 등록 해제 → 교체 → 등록으로 바꾸기로 적어 두었다.

다시 따져 보니 Caddy 를 빼면 잃는 것이 크다.

- EC2 는 한 대다. 지금 롤링은 같은 서비스 컨테이너를 하나 더 띄우고(`--scale svc=2`) Caddy 가 서비스 이름(Docker DNS)으로 둘 다에 붙었다가 옛 것이 빠지면 새 것만 받는 방식이다(`lb_try_duration`)
- ALB 는 대상을 "인스턴스 + 포트"로만 안다. 한 서버에서 같은 서비스 둘이 같은 호스트 포트를 쓸 수 없으므로, ALB 로 하려면 서비스마다 포트 두 개를 번갈아 쓰며 등록·해제하는 스크립트가 필요하다. 배포가 AWS API 에 묶여 로컬·개발 서버와 방식이 갈라진다
- 무중단 배포보다 큰 것(인스턴스 장애를 견디기, 여러 대)은 데이터(Postgres·Kafka·Redis·ES)를 밖으로 빼야 가능하고, 그 자리는 EKS 다(4-8절 "배포 방식 확장" 메모)

## 결정

### 1. 도메인이 있는 곳은 모두 호스트 방식, 경로 방식은 도메인이 없는 곳에만

| 환경 | 실행 | 방식 | 나누는 쪽 |
|---|---|---|---|
| 로컬 | compose | 호스트 (`localhost`·`admin.localhost`·`auth.localhost`, hosts 수정 없음) | Caddy |
| 도메인 없는 개발 서버(VM 등) | compose | 경로 (`IP/`·`IP/admin/`·`IP/auth/`) | Caddy |
| EC2 | compose | **호스트** (`app.klmin.dev`·`admin.klmin.dev`·`auth.klmin.dev`) | CloudFront → ALB → **Caddy** |
| EKS | Helm | 호스트 (`edge.mode: host`) | Envoy Gateway (HTTPRoute) |

도메인이 있는 환경이 같은 방식이라 로컬에서 되는 것이 EC2·EKS 에서도 같게 돈다. 경로 방식(`Caddyfile.path`, 화면의 `BASE_PATH`,
SAS 의 `X-Forwarded-Prefix`)은 도메인 없는 환경을 위해 **남긴다**(4-8절의 "path 분기 삭제"는 하지 않는다).

### 2. EC2 는 Caddy 를 남긴다

- 한 서버 안의 롤링(컨테이너 단위)은 지금처럼 Caddy 가 맡는다. ALB 는 EC2 의 `:80` 하나만 본다
- ALB 리스너 규칙은 호스트를 보지 않는다(앞단 확인 헤더만 본다). 어느 도메인으로 왔든 Caddy 로 넘기고, Caddy 가 Host 로 나눈다
- Caddy 는 `Caddyfile.host` 하나를 로컬·EC2 가 같이 쓴다. 다른 것은 환경변수뿐이다

| 환경변수 | 로컬(기본) | EC2 |
|---|---|---|
| `CADDY_WEB_SITE` | `http://localhost` | `:80` (관리자·인증이 아닌 모든 요청. ALB 헬스체크는 Host 가 IP 라 여기로) |
| `CADDY_ADMIN_SITE` | `http://admin.localhost` | `http://admin.<도메인>` (TLS 는 CloudFront·ALB 가 끝낸다) |
| `CADDY_AUTH_SITE` | `http://auth.localhost` | `http://auth.<도메인>` |
| `CADDY_TRUSTED_PROXIES` | `127.0.0.1/32` | VPC 대역 (ALB 가 붙인 `X-Forwarded-Proto: https` 를 믿는다) |
| `CADDY_LB_TRY_DURATION` | `0s` | `5s` (롤링) |

경로 방식과 같게 브라우저가 보낸 `X-Forwarded-Prefix`·`X-Forwarded-Host` 는 버린다.

### 3. 방식은 사이트 설정(Parameter Store)의 `CADDY_MODE` 로 고른다

`docker-compose.ec2.yml` 은 `Caddyfile.${CADDY_MODE}` 를 띄우고 `deploy.sh` 도 그 파일로 reload 한다. 호스트 방식의 사이트 설정:

```
CADDY_MODE=host
CADDY_ADMIN_SITE=http://admin.<도메인>
CADDY_AUTH_SITE=http://auth.<도메인>
PUBLIC_WEB_URL=https://<도메인>
PUBLIC_ADMIN_URL=https://admin.<도메인>
PUBLIC_AUTH_URL=https://auth.<도메인>          # SAS issuer
ADMIN_CLIENT_HOST=admin.<도메인>               # 이 호스트로 들어온 로그인은 gateway-admin 클라이언트
GATEWAY_WEB_HOME=https://<도메인>/
GATEWAY_ADMIN_HOME=https://admin.<도메인>/
WEB_POST_LOGOUT_REDIRECT_URIS=https://<도메인>/
ADMIN_BASE_PATH=/
AUTH_BASE_PATH=/
```

EKS Helm 의 `edge.mode: host` 가 만드는 값(`_helpers.tpl`)과 같다. Terraform 은 `domain`·`admin_domain`·`auth_domain` 이 모두 있으면
이 값을, 아니면 경로 방식 값을 만든다.

### 4. 바꾸는 배포의 영향

- SAS issuer 가 `https://<도메인>/auth` → `https://auth.<도메인>` 으로 바뀌어 모든 서비스가 새 설정으로 롤링되고, 이미 발급된
  토큰은 `iss` 가 달라 거절된다. **모두 다시 로그인한다**(Gateway 세션의 토큰 갱신도 실패 → 로그인 화면)
- 롤링 도중(서비스마다 바뀌는 몇 분)에는 issuer 가 섞여 로그인이 실패할 수 있다. 끝나면 정상이다
- Caddy 는 명령(Caddyfile)이 바뀌어 다시 만들어진다(몇 초 끊김)
- 화면 주소가 바뀐다: 관리자 `https://<도메인>/admin/` → `https://admin.<도메인>/`. 옛 주소는 사용자 화면의 SPA fallback 이 된다(리다이렉트는 두지 않는다)
- 외부 소셜 로그인은 없어 다른 콘솔의 redirect URI 는 고칠 것이 없다. 클라이언트 redirect URI 는 auth-service 가 시작할 때 DB 에 다시 넣는다

## 다음 단계 (이 ADR 범위 밖, 따로 결정)

→ [ADR 0039](0039-ec2-screens-cloudfront-s3.md) 로 제안했다.

화면 정적 파일을 CloudFront → S3(OAC, 비공개 버킷)로 옮긴다. web → admin → auth 순서로, 한 번에 하나씩.

- 호스트 방식이면 도메인 하나가 화면 하나라, 그 도메인의 기본 대상을 S3 로 바꾸고 `/api/*`·로그인 콜백·`/logout` 만 ALB 로 보내면 된다
- SPA 새로 고침은 S3 대상에만 붙인 CloudFront Function 으로 `index.html` 에 보낸다(배포 전체의 사용자 지정 오류 응답은 API 의 404 까지 바꾸므로 쓰지 않는다)
- auth 는 SAS 경로가 같은 도메인에 섞여 있어 마지막에 한다
- 화면이 빠져도 Caddy 는 Gateway·SAS 앞에서 롤링을 맡는다

## 고려한 다른 안

- **4-8절 그대로(ALB 규칙 + 서비스별 타깃 그룹, Caddy 제거)**: 한 서버에서 롤링하려면 포트 교대 등록·해제를 직접 짜야 하고, 배포가 AWS API 에 묶인다. 로컬·개발 서버에는 결국 Caddy 가 있어 환경마다 방식이 달라진다
- **EC2 는 경로 방식 유지**: 도메인이 있는데 EKS·로컬과 방식이 다르다. 화면을 S3 로 옮길 때 `BASE_PATH`·경로별 대상이 늘어 더 복잡하다
- **EC2 2대 이상(ASG)**: 데이터 계층을 관리형으로 빼야 하고 비용이 몇 배다. 고가용성은 EKS 가 보여 줄 자리다

## 남는 한계

- EC2 는 여전히 한 대(SPOF)다. 인스턴스 장애·교체는 전체 중단이다
- 인프라(Postgres·Kafka·ES) 설정 변경은 재생성이라 끊긴다(지금과 같다)
