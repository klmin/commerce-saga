# EC2 한 대에 배포 (Terraform + GitHub Actions OIDC + SSM)

EKS(ArgoCD 가 Git 을 끌어가는 pull 방식) 말고, **EC2 한 대에 compose 로 전체를 띄우고 CI 가 SSM 으로 배포 명령을 밀어 넣는** 방식(push)이다.
VPC·서브넷·IGW·NAT·ALB·보안 그룹·IAM(OIDC)·SSM 을 직접 다뤄 보는 용도. 이미지는 EKS 와 같은 GHCR 이미지(release 워크플로가 올린 것)를 쓴다.

> **실제 AWS 에 띄워 배포했다.** 이 Terraform 으로 서울 리전에 만들고, 2026-12-08 첫 배포부터 release 뒤 `deploy-ec2` 워크플로가 OIDC → SSM 으로 자동 배포했다(12-14 까지 성공 약 30번, 실패 5번). 켜 두면 월 약 $190(아래 "비용")이 든다.
> 저장소 변수(`AWS_DEPLOY_ROLE_ARN`, `EC2_INSTANCE_ID`)가 없는 곳(포크 등)에서는 `deploy-ec2` 가 아무것도 하지 않고 성공으로 끝난다.
>
> 실제 배포에서 겪은 실패와 고친 것:
>
> | 날짜 | 증상 | 원인 | 고친 것 |
> |---|---|---|---|
> | 12-08~12-09 | 첫 배포 실패 `compose build requires buildx 0.17.0 or later` | Amazon Linux 의 docker 패키지에 든 buildx 가 0.12 | user-data 가 GitHub 릴리스의 buildx 를 설치(#207) |
> | 12-09~12-10 | 자동 배포 3번 실패·롤백, gateway 가 뜨지 않음 | 롤링이 `--no-deps` 라 keys-init 을 부르지 않아, 새로 생긴 `gateway-client-key` 볼륨이 root 소유로 남음 | 롤링 전에 keys-init 을 먼저 돌림(#224) |

```mermaid
flowchart TB
  user["사용자<br/>도메인 셋 CNAME → CloudFront"]
  cf["CloudFront 배포 하나<br/>기본 = S3 화면 · 서버 경로 = ALB"]
  s3["S3 버킷 (비공개, OAC)<br/>web/ · admin/ · auth/"]
  ext["SSM · GHCR · GitHub<br/>(인터넷)"]
  igw["IGW (인터넷 게이트웨이)"]

  subgraph VPC["VPC 10.0.0.0/16"]
    subgraph PUB["public 서브넷 ×2 AZ"]
      subgraph SG_ALB["보안 그룹: ALB SG (CloudFront 원본 대역만 443)"]
        alb["ALB<br/>443: Host + 경로 + 비밀 헤더 규칙 (나머지 403)"]
      end
      nat["NAT 게이트웨이 (public-a)<br/>보안 그룹 없음 · private_app=true 일 때만"]
    end

    tg_gw["대상 그룹 gateway<br/>EC2 :8000·8001 · /actuator/health/readiness"]
    tg_sas["대상 그룹 auth-service<br/>EC2 :8086·8087 · /actuator/health/readiness"]

    subgraph PRIV["private 서브넷 (AZ a)"]
      subgraph SG_EC2["보안 그룹: EC2 SG"]
        subgraph EC2["EC2 · docker compose"]
          gw["Gateway (SCG · BFF)<br/>/api/* · 로그인 콜백 · /logout"]
          sas["auth-service (SAS)<br/>oauth2/* · /login · /signup 등"]
          svcs["서비스 7개<br/>product · search · order · inventory<br/>point · payment · notification"]
          infra["인프라<br/>Postgres · Kafka · Connect · Redis · ES · RustFS"]
          obs["관측성<br/>Alloy · Tempo · Loki · Prometheus · Grafana(127.0.0.1)"]
          gw -->|"서비스 이름:포트"| svcs
          gw -->|"토큰 교환 · JWKS"| sas
          gw --> infra
          sas --> infra
          svcs -->|"DB · Kafka 사가"| infra
        end
      end
    end
  end

  user --> cf -->|"화면 (Function 이 Host 로 폴더)"| s3
  cf -->|"서버 경로 + 비밀 헤더<br/>(X-Forwarded-Host·Prefix 지움)"| igw --> alb
  alb -->|"app.·admin. + SCG 경로"| tg_gw -->|":8000 (EC2 SG: ALB SG 에서만)"| gw
  alb -->|"auth. + SAS 경로"| tg_sas -->|":8086"| sas
  EC2 -.->|"나감 0.0.0.0/0 → NAT"| nat -.->|"0.0.0.0/0 → IGW"| ext
```

| 구분 | 붙는 곳 | 규칙 |
|---|---|---|
| ALB 보안 그룹 | ALB | 들어옴: 443 ← CloudFront 원본 대역(AWS 관리형 접두사 목록). 나감: EC2 SG 의 8000·8001·8086·8087 만 |
| EC2 보안 그룹 | EC2 | 들어옴: 8000·8001·8086·8087 ← ALB SG 만 (22 없음, 접속은 SSM). 나감: 전부 (NAT 로 GHCR·GitHub·SSM) |
| (없음) | NAT 게이트웨이 | 보안 그룹을 붙일 수 없다. 라우트 테이블로만 쓰인다 |
| 타겟 그룹 둘 | ALB 리스너 규칙 | gateway = EC2 :8000·8001, auth-service = EC2 :8086·8087(배포가 번갈아 쓸 포트를 미리 등록, 하나는 늘 unhealthy 가 정상, [ADR 0046](../../docs/adr/0046-ec2-edge-rolling-port-pair.md)). 헬스체크 각 앱의 `/actuator/health/readiness`(5초 × 2번). 밖에서 `/actuator` 는 규칙에 없어 403 |
| public 라우트 테이블 | public 서브넷 | `10.0.0.0/16 → local`, `0.0.0.0/0 → IGW` |
| private 라우트 테이블 | private 서브넷 | `10.0.0.0/16 → local`, `0.0.0.0/0 → NAT`, S3 → 게이트웨이 엔드포인트 |

보안 그룹과 타겟 그룹은 서브넷이 아니라 리소스(ALB·EC2)마다 붙는다. 서브넷 단위 방화벽(NACL)은 기본값(전부 허용) 그대로다.
`private_app = false` 면 NAT 가 없고 EC2 가 public 서브넷에 들어가 IGW 로 바로 나간다(보안 그룹 규칙은 같다).

### 배포 흐름 (main 머지 → 서버)

```mermaid
sequenceDiagram
  autonumber
  actor dev as 개발자
  participant gh as GitHub<br/>(main · release/eks)
  participant rel as release 워크플로
  participant ghcr as GHCR<br/>(public 이미지)
  participant dep as deploy-ec2 워크플로<br/>(environment ec2)
  participant iam as AWS STS · IAM<br/>(GitHub OIDC)
  participant ssm as SSM Run Command
  participant ec2 as EC2<br/>/opt/commerce-saga

  dev->>gh: PR squash 머지 (main)
  gh->>rel: push 이벤트
  rel->>ghcr: 바뀐 이미지 빌드·push (태그 = 커밋)
  rel->>gh: release/eks 에 release 커밋<br/>(release-tags.yaml = 이미지별 태그)
  rel-->>dep: workflow_run (성공일 때만, 수동 실행이면 ref 로 롤백)
  dep->>iam: OIDC 토큰으로 배포 역할 AssumeRole<br/>(sub = repo:…:environment:ec2 만 신뢰)
  iam-->>dep: 임시 자격 증명 (이 인스턴스에만 send-command)
  dep->>ssm: send-command (AWS-RunShellScript)
  ssm->>ec2: git checkout --detach <release 커밋><br/>bash deploy/ec2/deploy.sh (flock 으로 하나씩)
  ec2->>ec2: Parameter Store 사이트 설정 + 태그 → env 파일
  ec2->>ghcr: docker compose pull (앱 이미지만)
  ec2->>ec2: 바뀐 앱 서비스를 하나씩 롤링 (아래 그림)
  ec2->>ec2: compose up --wait (처음 배포·인프라 설정 변경)
  dep->>dep: 화면 파일을 S3 에 (upload-screens.sh)
  ssm-->>dep: 명령 결과·출력 (실행 취소하면 cancel-command)
```

### 서비스 하나 롤링 (`rollout.sh`)

```mermaid
flowchart LR
  a["옛 컨테이너<br/>트래픽 받는 중"] --> b["up --scale svc=2 --no-recreate<br/>새 설정으로 하나 더"]
  b --> c{"새 컨테이너<br/>healthy?<br/>(최대 300초)"}
  c -- "아니오 · unhealthy" --> r["새 컨테이너 삭제<br/>배포 실패 (옛 것 그대로)"]
  c -- "예 · 안쪽 서비스" --> d["docker stop 옛 컨테이너<br/>(Spring graceful shutdown)"]
  c -- "예 · Gateway·auth-service" --> g{"새 호스트 포트에<br/>ALB 헬스체크가 오나?<br/>(최대 60초)"}
  g -- "아니오" --> r
  g -- "예 · 15초 뒤" --> d
  d --> e["scale svc=1<br/>새 컨테이너만 남음"]
  b -. "새 주소가 DNS 에 먼저 들어감<br/>포트 열기 전엔 연결 거절" .-> f["부르는 쪽이 건너뜀<br/>Gateway: 다음 주소<br/>order→product: 1.1초 간격 2번 재시도"]
```

| 파일 | 내용 |
|---|---|
| `terraform/network.tf` | VPC, AZ 2개 × public·private 서브넷, IGW, NAT(하나, `private_app`), S3 게이트웨이 엔드포인트(무료) |
| `terraform/security.tf` | 보안 그룹 체인: CloudFront → ALB(443) → EC2(8000·8001·8086·8087, ALB 보안 그룹에서만). 22 없음 |
| `terraform/alb.tf` | ALB → Host + 경로 규칙 → 대상 그룹 gateway(:8000·8001)·auth-service(:8086·8087). 443 + 80→443. EC2 가 성립하는 조건(precondition) |
| `terraform/cdn.tf` | CloudFront 배포 하나, 화면 버킷(OAC), Function 둘(`spa-index.js` Host → 화면 폴더, `strip-forwarded.js` 앞단 헤더 지우기) |
| `terraform/compute.tf` | EC2(Amazon Linux 2023, IMDSv2, gp3 암호화), 사이트 설정(Parameter Store) |
| `terraform/user-data.sh.tftpl` | 첫 부팅: Docker·Compose·Buildx(서버에서 connect 빌드에 필요), `vm.max_map_count`, swap, 저장소 clone 까지만 |
| `terraform/iam.tf` | EC2 역할(SSM 연결·사이트 설정 읽기), GitHub OIDC 공급자, 배포 역할(이 인스턴스에만 Run Command) |
| `docker-compose.ec2.yml` | 로컬 전체 실행(`infra/docker-compose.app.yml`) 위에 얹는 차이: GHCR 이미지·태그, Gateway·auth-service 만 호스트 포트, Caddy·화면 nginx 끄기, 메모리 한도 |
| `deploy.sh` | 서버에서 도는 배포: 설정·태그 읽기 → 앱 이미지 pull(인프라는 버전 고정) → 바뀐 앱 서비스 롤링 → 나머지 `compose up` |
| `rollout.sh` | 서비스 하나 롤링. `tests/rollout-test.sh` 가 가짜 ALB 로 요청을 보내며 실패가 없는지 확인(CI `infra`) |
| `.github/workflows/deploy-ec2.yml` | release 가 끝나면(또는 수동) 같은 release 커밋을 SSM 으로 배포 |

## 비용 (서울 리전, 켜 둔 채 한 달, 대략)

| 항목 | 금액 | 줄이는 법 |
|---|---|---|
| EC2 t4g.xlarge (16GiB) | 약 $120 | 안 쓸 때 중지(디스크·IP 요금은 남음). 8GiB 는 모자란다(실사용 약 10GiB) |
| NAT Gateway | 약 $45 + 처리량 | `private_app = false` (EC2 를 public 서브넷에) |
| ALB | 약 $20 + 사용량 | |
| public IPv4 (ALB 2개, NAT 1개, `private_app=false` 면 EC2 1개) | 개당 약 $3.6 | |
| EBS gp3 50GB | 약 $5 | |

처음 만들자마자 AWS Budgets 알림을 걸어 둔다. 다 쓰면 `terraform destroy`.

## 처음 한 번

필요: 도메인 셋(아래 "도메인과 CloudFront"), AWS CLI(로그인된 관리자, 예: `aws sso login`), Terraform 1.6+, [Session Manager 플러그인](https://docs.aws.amazon.com/systems-manager/latest/userguide/session-manager-working-with-install-plugin.html)(서버 접속·Grafana 용).

1. **release/eks 에 이 디렉터리가 있어야 한다.** 이 변경이 main 에 머지되면 release 워크플로가 release 커밋을 만든다. GHCR 패키지는 public 이어야 한다(EKS 와 같다, [deploy/README.md](../README.md) "EKS 에 올리기")
2. 인프라 만들기
   ```bash
   cd deploy/ec2/terraform
   cp terraform.tfvars.example terraform.tfvars   # 도메인 셋·인증서 둘을 넣는다 (필수, ADR 0042)
   terraform init
   terraform apply
   ```
   EC2 가 처음 부팅하며 Docker 를 깐다(2~3분). 아직 아무것도 안 떠 있어 서버 경로는 502·503 이 정상이다
3. GitHub 저장소 변수 (Settings → Secrets and variables → Actions → Variables)
   ```bash
   gh variable set AWS_DEPLOY_ROLE_ARN --body "$(terraform output -raw deploy_role_arn)"
   gh variable set EC2_INSTANCE_ID --body "$(terraform output -raw instance_id)"
   gh variable set SCREENS_BUCKET --body "$(terraform output -raw screens_bucket)"
   ```
4. Actions → **deploy-ec2** → Run workflow (ref 비움 = release/eks 최신). 첫 배포는 이미지 13개를 받고 전부 띄워 10~15분
5. 세 도메인 DNS 를 `terraform output cloudfront_domains` 로 걸고 접속: `shop.`(사용자), `admin.`(관리자), `auth.`(로그인). EKS 와 같이 개발용 시드 사용자는 없다(가입해서 쓴다). 다른 회원에게 관리자 권한을 줄 최고 관리자는 이미 있는 관리자 한 명을 SQL 로 정한다 ([ADR 0066](../../docs/adr/0066-super-admin.md))

그 뒤로는 **main 머지만 하면 된다**: release 가 바뀐 이미지만 GHCR 에 올리고 → deploy-ec2 가 바뀐 서비스만 바꾸고 화면을 S3 에 올린다.

## 도메인과 CloudFront (필수, [ADR 0039](../../docs/adr/0039-ec2-screens-cloudfront-s3.md)·[ADR 0042](../../docs/adr/0042-ec2-edge-single-cloudfront-no-caddy.md))

EC2 는 화면마다 도메인을 두는 **호스트 방식**(`shop.example.com`·`admin.example.com`·`auth.example.com`)에 CloudFront 를 앞에 둘 때만 성립한다.
Caddy·화면 nginx 가 없어서다: 화면은 S3, 서버 경로는 ALB 가 Host + 경로로 Gateway·auth-service 에 바로 보낸다.
도메인 셋·인증서 둘·`screens_on_s3 = true`·`alb_cloudfront_only = true` 중 하나라도 빠지면 `terraform plan` 이 멈춘다(대상 그룹의 precondition).
도메인 없이 띄우려면 compose 개발 서버(경로 방식)를 쓴다.

1. ACM 인증서 둘(세 도메인을 모두 덮게, 예: `*.example.com`, DNS 검증 CNAME 을 도메인 DNS 에): 서울 리전(`certificate_arn`, ALB) + us-east-1(`cloudfront_certificate_arn`, CloudFront)
2. `terraform.tfvars` 에 도메인 셋·인증서 둘·`screens_on_s3 = true`·`alb_cloudfront_only = true` → `terraform apply`
3. 세 도메인 DNS 를 `terraform output cloudfront_domains` 의 주소로 (CNAME, 배포 하나라 셋 다 같은 주소)
4. deploy-ec2 를 다시 실행 (공개 주소가 바뀌면 auth-service·Gateway 가 새 설정으로 다시 만들어진다. 로그인 issuer·redirect URI 가 이 주소다)

| 경로 | CloudFront → | ALB 규칙 → |
|---|---|---|
| 기본 | S3 버킷(비공개, OAC). Function(`terraform/spa-index.js`)이 Host 로 화면 폴더(`web/`·`admin/`·`auth/`)를 붙이고 SPA 경로는 그 화면의 `index.html`. 모르는 Host 는 404 | (가지 않음) |
| Gateway `/api/*`·`/oauth2/authorization/*`·`/login/oauth2/code/*`·`/logout` | ALB (캐시 안 함, Host·쿠키 그대로, `X-Forwarded-Host`·`Prefix` 는 Function `strip-forwarded.js` 가 지움) | Host `shop.`·`admin.` → gateway :8000 |
| SAS `/oauth2/*`·`/.well-known/*`·`/userinfo`·`/connect/logout`·`/login`·`/signup`·`/csrf`·`/sessions`·`/sessions/*`·`/account/*`·`/social/*` | 위와 같음 | Host `auth.` → auth-service :8086 |
| 그 밖(다른 도메인의 서버 경로, `/actuator` 등, CloudFront 를 거치지 않은 요청) | | 403 |

경로 목록은 Terraform 한 곳(`terraform/cdn.tf` 의 `scg_paths`·`sas_paths`)에서 CloudFront 동작과 ALB 규칙이 같이 쓴다. 로컬 compose 의 `infra/caddy/Caddyfile.host` `@scg`·`@sas` 와 같게 둔다(한쪽을 고치면 다른 쪽도, EKS 는 Envoy `HTTPRoute`).
ALB 규칙 하나의 조건 값은 5개까지라(Host·경로·비밀 헤더 값을 모두 센다) Terraform 이 경로를 묶어 규칙 여섯 개로 나눈다.

화면 파일은 deploy-ec2 가 서버 배포 뒤에 올린다(`deploy/ec2/upload-screens.sh`, release 이미지에서 꺼내 다시 빌드하지 않음, 저장소 변수 `SCREENS_BUCKET`).
자산(`assets/`)은 지우지 않아 옛 화면을 연 브라우저도 깨지지 않고, `index.html` 은 no-cache 라 캐시 무효화가 필요 없다.
`check-cdn.sh` 로 세 도메인을 확인한다(화면이 S3 에서 오는지, `index.html` no-cache·자산 1년, SPA 경로, 없는 자산 404, API·로그인 경로는 ALB, 위조한 `X-Forwarded-Host`·`Prefix` 가 로그인 주소에 들어가지 않는지, ALB 직접 요청은 막히는지):

```bash
alb=$(terraform output -raw alb_dns_name)
deploy/ec2/check-cdn.sh web shop.example.com s3 "$alb"
deploy/ec2/check-cdn.sh admin admin.example.com s3 "$alb"
deploy/ec2/check-cdn.sh auth auth.example.com s3 "$alb"
```

ALB 가 `X-Forwarded-For` 에 CloudFront 원본 주소를 붙인다. Terraform 이 그 주소 목록(AWS 관리형 접두사 목록)을 사이트 설정 `CDN_TRUSTED_PROXIES` 로 넣고, Gateway·auth-service 가 믿는 프록시로 건너뛰어 rate limit·로그인 잠금을 실제 사용자 IP 로 센다. AWS 가 목록을 바꾸므로 가끔 `terraform apply` 뒤 다시 배포한다.
CloudFront 는 Host 를 넘기므로 ALB 인증서(`certificate_arn`)가 세 도메인을 덮어야 한다(CloudFront 가 그 이름으로 원본 인증서를 확인한다).

Terraform 을 바꾸면 `terraform test` 로 설정 조합을 확인한다(mock 공급자, AWS 계정 필요 없음. CI `terraform`).

### Caddy 가 있던 환경에서 옮기기 (ADR 0042 의 42-2)

**42-1(CloudFront 배포 하나, 화면 S3, ALB 잠금)을 먼저 적용해 화면이 S3 에서 뜨는 것을 본 뒤**에 한다. 42-1 의 절차는 PR klmin/commerce-saga#263 머지 커밋(`ec80cdd`)의 이 문서 "CloudFront" 절이다.
42-2 가 main 에 머지되면 release 뒤 deploy-ec2 가 저절로 돈다. 그래서 순서가 정해져 있다:

0. 머지 전에 42-2 브랜치에서 CloudFront 만 먼저 바꾼다. 서버 경로 동작에 헤더 지우는 Function 이 붙는다(몇 분). Caddy 도 같은 헤더를 지우므로 지금 길에는 영향이 없고,
   Caddy 가 빠지는 순간 헤더 정리가 비는 틈이 없어진다
   ```bash
   terraform apply -target='aws_cloudfront_distribution.screens[0]'
   ```
1. 42-2 를 머지한다 → release → deploy-ec2 가 Gateway·auth-service 를 호스트 포트(8000·8086)로 다시 만들고 Caddy·화면 컨테이너를 내린다.
   **이때부터 apply 가 끝날 때까지 API·로그인이 안 된다**(ALB 가 아직 Caddy :80 을 본다). 화면은 S3 라 뜬다
2. deploy-ec2 가 끝나면 바로 `terraform apply` (대상 그룹 둘·규칙 다섯·보안 그룹 8000·8086·헤더 지우는 Function. 리스너는 `moved` 로 그대로).
   ALB 헬스체크가 두 번 통과하면(약 10초) 받는다
3. `check-cdn.sh` 로 세 도메인을 확인한다

apply 를 먼저 하면 deploy-ec2 가 끝날 때까지(release 빌드부터 수십 분) 끊기므로 배포 → apply 순서가 짧다.

### 이미 돌고 있는 환경에 포트 하나씩 더 등록하기 (ADR 0046 의 46-2)

배포가 새 컨테이너를 옆 포트에 띄울 수 있게 ALB 쪽을 먼저 준비한다. **46-3(compose 포트 범위)을 머지하기 전에** 한다. 먼저 머지하면
새 컨테이너가 ALB 가 모르는 포트로 가서 API·로그인이 끊긴다. 이 준비만 한 상태에서는 지금 배포가 그대로 돈다.

콘솔에서는 이 순서로 한다. 1 이 먼저여야 한다: 지금 경로(`/actuator/health`)는 Redis 가 멈춰도 503 이라, 대상이 둘이면 ALB 가 비어 있는 포트로도 보낸다.

1. EC2 → 대상 그룹 → gateway·auth-service 각각 → 상태 검사 → 편집 → 경로 `/actuator/health/readiness`. 대상이 healthy 인지 본다
2. EC2 보안 그룹 → 인바운드 규칙 추가: 사용자 지정 TCP 8001, 8087 ← ALB 보안 그룹
3. ALB 보안 그룹 → 아웃바운드가 포트별로 막혀 있으면 8001, 8087 → EC2 보안 그룹 추가(모든 트래픽 허용이면 건너뛴다)
4. 대상 그룹 gateway → 대상 등록 → 같은 인스턴스, 포트 8001. auth-service → 같은 인스턴스, 포트 8087
5. 대상 그룹마다 하나 healthy, 하나 unhealthy 면 끝이다. `check-cdn.sh` 로 세 도메인을 확인한다

경보를 `UnHealthyHostCount` 로 걸었다면 `HealthyHostCount < 1` 로 바꾼다. Terraform 으로 만든 환경은 `terraform apply` 로 같은 결과가 된다.

## Loki·Tempo 를 S3 에 ([ADR 0040](../../docs/adr/0040-observability-s3-storage.md))

기본은 서버 디스크(컨테이너 안)라 Loki·Tempo 컨테이너를 다시 만들면 로그·trace 가 사라진다. 이미 있는 버킷을 주면 그 버킷의 `loki/`·`tempo/` 아래에 남긴다.

```hcl
observability_bucket = "tfd-dev"   # terraform.tfvars
```

1. `terraform apply`: 버킷이 있는지 보고(없으면 plan 에서 실패) 그 리전을 읽어 사이트 설정에 `OBS_BUCKET`·`OBS_S3_REGION`·`OBS_S3_ENDPOINT` 를 넣는다.
   인스턴스 역할에는 그 버킷의 `loki/*`·`tempo/*` 만 읽기·쓰기·지우기와 버킷 목록(없는 객체가 403 이 아니라 404 가 되게. 다른 키 이름도 보인다)을 준다. 키는 만들지 않는다(인스턴스 역할)
2. deploy-ec2 를 다시 돌린다. `deploy.sh` 가 `OBS_BUCKET` 을 보고 `infra/docker-compose.obs-s3.yml`·`deploy/ec2/docker-compose.ec2-obs-s3.yml` 을 붙여
   Loki·Tempo 를 다시 만든다(그 전까지 디스크에 있던 로그·trace 는 옮기지 않는다)
3. 확인: Grafana 에서 로그·trace 가 보이고, 몇 시간 뒤 `aws s3 ls s3://tfd-dev/loki/`·`aws s3 ls s3://tfd-dev/tempo/` 에 객체가 생긴다
   (Loki chunk 는 최대 2시간 모았다가 올리고 정상 종료할 때는 바로 올린다. Tempo block 은 30초쯤 뒤 올린다)

- 보존은 Loki compactor 와 Tempo backend worker 가 지킨다(로그 14일, trace 7일). 버킷의 수명 주기·버킷 정책은 건드리지 않는다(버킷에 하나뿐인 설정이라 다른 규칙을 덮는다)
- 되돌리기: `observability_bucket` 을 비우고 apply → 다시 배포. 버킷의 `loki/`·`tempo/` 는 그대로 남으니 필요 없으면 지운다

## 토스 테스트 결제 ([ADR 0043](../../docs/adr/0043-toss-payments-test-integration.md))

기본은 가짜 PG(화면에 "테스트 결제" 버튼)다. 토스로 바꾸면 화면이 토스 결제창을 띄우고 payment-service 가 토스 API 로 승인·조회·취소한다. **테스트 키만 받는다**(실결제 없음). 토스페이먼츠 개발자센터 → API 키에서 둘 중 한 세트:

| 키 세트 | 클라이언트 / 비밀 | 화면 | 받는 조건 |
|---|---|---|---|
| API 개별 연동 키 | `test_ck_…` / `test_sk_…` | 결제 버튼 → 토스 결제창(카드·간편결제) | 가입만 하면 "개발 연동 체험 상점"으로. 개발자센터 API 로그·테스트 결제내역에 보인다 |
| 결제위젯 연동 키 | `test_gck_…` / `test_gsk_…` | 결제수단·약관을 화면 안에 그리는 결제위젯 | 전자결제 신청(사업자번호) 뒤. 신청 전에는 문서의 공용 키(`_docs_`)뿐이라 내 개발자센터에 기록이 남지 않는다 |

화면은 클라이언트 키 접두사로 결제창·결제위젯을 고른다. 비밀 키는 같은 세트여야 한다(섞으면 토스가 `INVALID_API_KEY`)

1. `terraform.tfvars` 에 PG 와 클라이언트 키(공개 값)
   ```hcl
   payment_gateway = "toss"
   toss_client_key = "test_ck_..."   # 또는 test_gck_...
   ```
2. `terraform apply`: 사이트 설정에 `PAYMENT_GATEWAY`·`TOSS_CLIENT_KEY`·`TOSS_SECRET_KEY_PARAM`(비밀 키 파라미터 이름)이 들어가고, 인스턴스 역할이 그 파라미터 하나를 읽을 수 있게 된다
3. 비밀 키는 Terraform 밖에서 SecureString 으로 넣는다(값이 state·사이트 설정에 남지 않게). 셸 기록에 남지 않게 입력받는다
   ```bash
   read -rs TOSS_SECRET_KEY   # test_sk_... (위젯이면 test_gsk_...) 붙여 넣고 Enter (화면에 안 보임)
   aws ssm put-parameter --region ap-northeast-2 --name "$(terraform output -raw toss_secret_key_param)" \
     --type SecureString --value "$TOSS_SECRET_KEY" --overwrite
   unset TOSS_SECRET_KEY
   ```
4. deploy-ec2 를 다시 돌린다. `deploy.sh` 가 파라미터를 복호화해 root 만 읽는 `/var/lib/commerce-saga/secret.env` 에 두고 payment-service 에만 환경 변수로 넘긴다.
   파라미터가 없거나 테스트 키가 아니거나 클라이언트 키와 세트가 다르면 배포가 멈춘다(값은 출력하지 않는다). 클라이언트 키도 `test_gck_`·`test_ck_` + 영문·숫자·`_` 가 아니면 멈추고, 공개 값이라 그 값을 그대로 보여 준다(문서에서 복사할 때 끝의 `.` 이 따라오기 쉽다). 키를 바꾸면 put-parameter 뒤 다시 배포 → payment-service 만 롤링된다
5. 확인: 사용자 화면에서 주문 → 결제창(또는 결제위젯) → 결제 → 주문 완료. 내 키(`_docs_` 가 아닌 키)면 토스 개발자센터의 API 로그·테스트 결제내역에도 보인다

- 비밀 키는 서버의 `docker inspect payment-service` 에는 보인다(root 만). 서버 셸에 들어올 수 있는 사람은 이미 DB 비밀번호도 본다
- 되돌리기: `payment_gateway = "fake"` → apply → 다시 배포. 결제 대기 중이던 주문은 화면이 테스트 결제 버튼으로 바뀌고, 토스로 이미 승인된 주문의 취소·환불은 토스로 가지 않는다(가짜 PG 로 간다). 바꾸기 전에 진행 중인 주문이 없을 때 바꾼다

## 경보를 Discord 로 ([ADR 0013](../../docs/adr/0013-observability.md) "경보 전달")

서비스 다운, 환불 실패, 커넥터 중단 같은 경보(ADR 0013 의 경보 표)를 Discord 채널로 받는다. 급한 것(critical)은 바로 보내고 30분마다 다시, 나머지는 2분 모았다가 보낸다. 풀리면 풀렸다고도 보낸다. 켜지 않으면 Grafana 에서만 보인다.

1. Discord 채널 설정 → 연동 → 웹후크 → 새 웹후크 → URL 복사. CI·배포 알림(`notify.yml`)과 채널을 나누는 것이 좋다. 주소를 아는 사람은 누구나 그 채널에 쓸 수 있으므로 비밀값으로 다룬다
2. Systems Manager → Parameter Store(EC2 와 같은 리전)에 SecureString `/commerce-saga/ec2/discord-webhook-url` 로 넣는다. KMS 키는 기본값(`alias/aws/ssm`)
3. 인스턴스가 그 값을 읽게 하고 사이트 설정에 이름을 적는다
   - **Terraform 으로 만든 환경**: `discord_alerts = true` → `terraform apply`
   - **콘솔로 만든 환경**(실제 사이트): 인스턴스 역할의 `ssm:GetParameter` 정책 `Resource` 에 `arn:aws:ssm:<리전>:<계정>:parameter/commerce-saga/ec2/discord-webhook-url` 을 더하고, **그 다음에** 사이트 설정 파라미터(`app_parameter`) 끝에 한 줄을 더한다
     ```
     DISCORD_WEBHOOK_PARAM=/commerce-saga/ec2/discord-webhook-url
     ```
4. deploy-ec2 를 다시 돌린다. 로그에 `경보 보내기: Discord` 가 나온다. 파라미터를 못 읽거나 웹훅 주소가 아니면 컨테이너를 바꾸기 전에 멈춘다(값은 출력하지 않는다)
5. 시험 경보를 보내 본다. 서버 셸(SSM Session Manager, root)에서. 약 5분 뒤 풀렸다는 메시지도 온다
   ```bash
   docker exec commerce-saga-alertmanager-1 amtool --alertmanager.url=http://localhost:9093 alert add TestAlert severity=critical --annotation='summary=시험 경보입니다'
   ```

- 끄기: 사이트 설정의 그 줄을 지우고(Terraform 은 `discord_alerts = false`) 다시 배포

## 첫 최고 관리자 ([ADR 0066](../../docs/adr/0066-super-admin.md))

최고 관리자(`SUPER_ADMIN`)가 한 명도 없으면 auth-service 가 `orderly_owner` 를 만든다. 비밀번호를 넣지 않으면 만들지 않는다. 어느 쪽이든 이 아이디로는 가입할 수 없다.

1. 비밀번호를 정한다: 8~64자, 영문·숫자와 `_ . ~ + / = -` 만(compose 가 `$`·따옴표·`#` 을 해석한다)
2. Systems Manager → Parameter Store(EC2 와 같은 리전)에 SecureString `/commerce-saga/ec2/bootstrap-admin-password` 로 넣는다. KMS 키는 기본값(`alias/aws/ssm`)
3. 인스턴스가 그 값을 읽게 하고 사이트 설정에 이름을 적는다
   - **Terraform 으로 만든 환경**: `bootstrap_admin = true` → `terraform apply`
   - **콘솔로 만든 환경**(실제 사이트): 인스턴스 역할의 `ssm:GetParameter` 정책 `Resource` 에 `arn:aws:ssm:<리전>:<계정>:parameter/commerce-saga/ec2/bootstrap-admin-password` 를 더하고, **그 다음에** 사이트 설정 파라미터(`app_parameter`) 끝에 한 줄을 더한다
     ```
     BOOTSTRAP_ADMIN_PASSWORD_PARAM=/commerce-saga/ec2/bootstrap-admin-password
     ```
4. deploy-ec2 를 다시 돌린다. 로그에 `첫 최고 관리자: orderly_owner` 가 나온다. 파라미터를 못 읽거나 형식이 다르면 컨테이너를 바꾸기 전에 멈춘다(값은 출력하지 않는다)
5. 관리자 화면에 `orderly_owner` 로 로그인하고, 내 계정에서 이메일을 등록한다(비밀번호를 잊었을 때 필요하다)

- 만들어졌으면 사이트 설정의 그 줄과 파라미터를 지워도 된다. 계정은 DB 에 남는다. 비밀번호는 화면에서 바꾼다
- auth-service 로그에 "아이디 orderly_owner 가 이미 있어" 가 나오면 이 아이디가 막히기 전에 누가 가입한 것이다. `docker-compose.ec2.yml` 의 `AUTH_BOOTSTRAP_ADMIN_LOGIN_ID` 를 바꿔 다시 배포한다

## 이메일 인증·소셜 로그인 ([ADR 0044](../../docs/adr/0044-social-login-email-verification.md))

기본은 꺼짐: 이메일 없이 가입하고 비밀번호 찾기·소셜 버튼·내 계정 메뉴가 없다. 이메일 인증을 켠 뒤 소셜 회사를 하나씩 더할 수 있다(소셜 가입은 이메일 인증으로 끝난다).

메일은 Resend(SMTP)로 보낸다. SES 를 쓰려면 아래 "메일을 SES 로 보내기"를 본다.

1. Resend 준비: 가입 → Domains 에 `mail_from` 의 도메인 추가 → 화면에 나온 DNS 값을 그대로 DNS 에 등록(`klmin.dev` 는 DKIM TXT `resend._domainkey` 와 CNAME `rsend`·`send`. Cloudflare 면 "DNS only") → Verified 확인 → API Keys 에서 **Sending access** 권한만 있는 키 만들기. 이 키가 SMTP 비밀번호다
   - Resend 의 받기(Receiving)는 켜지 않는다. 루트 도메인의 MX·SPF 는 Cloudflare Email Routing(받기)이 쓰므로 그대로 둔다
   - 무료는 하루 100통·한 달 3,000통. 넘으면 그날은 가입·비밀번호 찾기가 막힌다
2. 회사 콘솔에 앱을 등록한다. 리디렉션 URI 는 `https://<auth_domain>/social/callback/<회사>`

   | 회사 | 콘솔 | 설정 |
   |---|---|---|
   | `google` | Google Cloud → API 및 서비스 → 사용자 인증 정보 | OAuth 클라이언트(웹 애플리케이션), 범위 `openid`·`email` |
   | `kakao` | Kakao Developers | 카카오 로그인·OpenID Connect 켜기, client-id 는 REST API 키, 클라이언트 시크릿 켜기. 이메일 동의 항목은 비즈 앱만 → 아니면 `scopes = "openid"` |
   | `naver` | NAVER Developers | 네이버 로그인, 받을 항목은 이메일만. 검수 전에는 등록한 테스트 계정만 로그인된다 |

3. 비밀값을 SecureString 으로 넣는다. 리전은 EC2 와 같다. 값이 셸 기록에 남지 않게 입력받는다
   - Resend API 키: `/<name>/ec2/smtp-password`
   - 회사의 client secret: `/<name>/ec2/<회사>-client-secret`
   ```bash
   read -rs SECRET   # 붙여 넣고 Enter (화면에 안 보임)
   aws ssm put-parameter --region <EC2 리전> --name /commerce-saga/ec2/smtp-password \
     --type SecureString --value "$SECRET" --overwrite
   unset SECRET
   ```
4. AWS 설정을 바꾼다. **인프라를 이 Terraform 으로 만들었는지에 따라 다르다**

   **Terraform 으로 만든 환경**: `terraform.tfvars` 에 넣고(client-id 는 공개 값) `terraform apply`. 사이트 설정, 인스턴스 역할 권한, CloudFront·ALB 의 `/account/*`·`/social/*` 가 함께 바뀐다
   ```hcl
   email_verification = true
   mail_smtp          = { host = "smtp.resend.com", username = "resend" }
   social_providers = {
     google = { client_id = "....apps.googleusercontent.com" }
     kakao  = { client_id = "...", scopes = "openid" }   # 비즈 앱이면 scopes 를 뺀다
     naver  = { client_id = "..." }
   }
   ```

   **콘솔로 만든 환경**(실제 사이트, [PROGRESS 4-9절](../../docs/PROGRESS.md)): `terraform apply` 를 하지 않는다. state 에 없는 자원을 모두 새로 만들려 한다. 아래를 **순서대로** 한다. 앞단 경로보다 사이트 설정을 먼저 바꾸면 코드 요청이 S3 로 가서 새 가입이 막힌다
   1. ALB 443 리스너에 규칙 추가: 조건은 다른 auth-service 규칙과 같은 원본 확인 헤더 + Host `<auth_domain>` + 경로 `/account/*`·`/social/*`, 전달은 auth-service 대상 그룹, 우선순위는 마지막 403 규칙보다 앞
   2. CloudFront 동작 둘 추가(`/account/*`, `/social/*`): 다른 서버 경로 동작(예: `/sessions/*`)과 같게. ALB 원본, 메서드 7개, CachingDisabled, AllViewer, viewer request 에 앞단 헤더를 지우는 Function
   3. 배포가 끝나면 확인. `401` 이면 auth-service 까지 간 것이다. `200 text/html` 이면 아직 S3 로 가고(CloudFront 동작), `403` 이면 ALB 규칙이 없다
      ```bash
      curl -s -o /dev/null -w '%{http_code} %{content_type}\n' https://<auth_domain>/account/profile
      curl -s -o /dev/null -w '%{http_code} %{content_type}\n' https://<auth_domain>/social/signup   # 200 text/html 이나 403 만 아니면 된다
      ```
   4. 인스턴스 역할에 인라인 정책 추가(계정 id·리전을 바꾸고, 켜는 회사의 파라미터만 적는다)
      ```json
      {
        "Version": "2012-10-17",
        "Statement": [
          {
            "Effect": "Allow",
            "Action": "ssm:GetParameter",
            "Resource": [
              "arn:aws:ssm:<리전>:<계정>:parameter/commerce-saga/ec2/smtp-password",
              "arn:aws:ssm:<리전>:<계정>:parameter/commerce-saga/ec2/google-client-secret"
            ]
          }
        ]
      }
      ```
   5. 사이트 설정 파라미터에 줄을 더한다. 켜지 않는 회사의 줄은 뺀다. 이름은 서버의 `/etc/commerce-saga/bootstrap.env` 에 있는 `SITE_ENV_PARAM` 이다: 실제 사이트는 `app_parameter`, Terraform 으로 만들면 `/<name>/ec2/site-env`
      ```
      EMAIL_VERIFICATION=true
      MAIL_SENDER=smtp
      MAIL_SMTP_HOST=smtp.resend.com
      MAIL_SMTP_PORT=587
      MAIL_SMTP_USERNAME=resend
      MAIL_SMTP_PASSWORD_PARAM=/commerce-saga/ec2/smtp-password
      AUTH_GOOGLE_CLIENT_ID=....apps.googleusercontent.com
      AUTH_GOOGLE_CLIENT_SECRET_PARAM=/commerce-saga/ec2/google-client-secret
      AUTH_KAKAO_CLIENT_ID=...
      AUTH_KAKAO_CLIENT_SECRET_PARAM=/commerce-saga/ec2/kakao-client-secret
      AUTH_KAKAO_SCOPES=openid
      AUTH_NAVER_CLIENT_ID=...
      AUTH_NAVER_CLIENT_SECRET_PARAM=/commerce-saga/ec2/naver-client-secret
      ```
5. deploy-ec2 를 다시 돌린다. auth-service·gateway 는 롤링이라 끊기지 않는다(ADR 0046). 설정이 일부만 있거나 SMTP 비밀번호·켠 회사의 시크릿이 없으면 컨테이너를 바꾸기 전에 멈춘다(값은 출력하지 않는다)
6. 확인: 가입 화면에서 코드 메일이 오는지, 회사마다 로그인 → 가입 마무리 → 내 계정에서 연결·해제

- 회사 하나만 끄기: `social_providers`(콘솔 환경은 사이트 설정의 그 회사 줄)에서 빼고 → 다시 배포. 그 회사로만 가입한 회원은 로그인할 수 없게 된다
- 모두 되돌리기: 세 변수(`email_verification`·`mail_smtp`·`social_providers`, 콘솔 환경은 위에서 더한 줄)를 지우고 → 다시 배포. 앞단 경로는 그대로 둬도 된다. 이미 인증한 이메일과 연결은 DB 에 남는다
- API 키·client secret 을 바꾸면 SecureString 을 덮어쓰고 다시 배포한다. 옛 키는 새 키로 메일이 가는 것을 본 뒤에 지운다

### 메일을 SES 로 보내기 (선택)

비밀 키 없이 인스턴스 역할로 보낸다. **샌드박스에서는 검증된 도메인(`@klmin.dev`) 주소로만 가입된다**(다른 주소는 "메일을 보내지 못했습니다"). 해제는 계정 전체의 심사다(SES 콘솔 → Account dashboard).

1. EC2 와 같은 리전의 SES 에 `mail_from` 의 도메인 identity(DKIM 확인)
2. Terraform 은 `mail_smtp` 를 뺀다. 콘솔 환경은 사이트 설정의 `MAIL_SMTP_*` 대신 `MAIL_SENDER=ses`·`MAIL_SES_REGION=<SES 리전>`, 역할 정책의 `smtp-password` 대신 아래 문장
   ```json
   {
     "Effect": "Allow",
     "Action": "ses:SendEmail",
     "Resource": "arn:aws:ses:<리전>:<계정>:identity/klmin.dev",
     "Condition": { "StringEquals": { "ses:FromAddress": "no-reply@klmin.dev" } }
   }
   ```

## 운영

```bash
# 서버 셸 (22 포트·키 없이, IAM 권한으로)
$(terraform output -raw ssm_shell)
sudo -i && cd /opt/commerce-saga
DC="docker compose -f infra/docker-compose.yml -f infra/docker-compose.app.yml -f deploy/ec2/docker-compose.ec2.yml --env-file /var/lib/commerce-saga/site.env --env-file /var/lib/commerce-saga/release.env --env-file /var/lib/commerce-saga/secret.env"
# Loki·Tempo 를 S3 에 두면(사이트 설정에 OBS_BUCKET) 두 파일을 더 붙인다. 빼고 up 하면 디스크 저장으로 다시 만든다
# DC="${DC/ --env-file/ -f infra/docker-compose.obs-s3.yml -f deploy/ec2/docker-compose.ec2-obs-s3.yml --env-file}"
$DC ps
$DC logs -f --tail 100 order-service

# Grafana → 내 PC http://localhost:3030 (서버 밖으로는 열지 않는다)
$(terraform output -raw ssm_grafana)
```

- **롤백**: Actions → deploy-ec2 → Run workflow, ref 에 옛 release 커밋 (`git log --first-parent origin/release/eks`). EKS 의 롤백(release/eks 를 되돌림)과 달리 브랜치는 그대로 두고 EC2 만 옛 커밋으로 돌린다. 다음 release 가 끝나면 다시 최신으로 간다
- **배포 로그**: 워크플로 로그(SSM 출력 앞 24,000자). 첫 부팅 로그는 서버의 `/var/log/cloud-init-output.log`
- **멈춘 롤링**: deploy.sh 가 "컨테이너가 여러 개다" 로 멈추면 `$DC ps <서비스>` 로 보고 옛 컨테이너를 `docker rm -f` 한 뒤 다시 배포

## 결정

- **레지스트리는 GHCR 그대로**(ECR 아님): release 워크플로가 이미 이미지별 태그로 올리고, public 이라 서버에 레지스트리 로그인·토큰이 없다. ECR 로 바꾸려면 release 의 push 대상을 ECR 로, EC2 역할에 `AmazonEC2ContainerRegistryReadOnly`, deploy.sh 앞에 `aws ecr get-login-password | docker login`
- **배포 명령은 SSM Run Command**(SSH·CodeDeploy 아님): 들어오는 포트·SSH 키가 없다. Actions 의 `concurrency` 와 별도로 서버에서도 `flock`(`/run/commerce-saga-deploy.lock`)으로 checkout 부터 배포 끝까지 하나씩만 돌고, Actions 실행을 취소하면 SSM 명령도 취소를 요청한다. CI 는 OIDC 로 1시간짜리 자격 증명만 받고, 배포 역할은 `AWS-RunShellScript` × 이 인스턴스에만 쓸 수 있다. 신뢰 정책이 `environment:ec2` 의 잡만 받아 PR·포크에서는 못 쓴다
- **outbox 는 Debezium 으로 보낸다**(스케줄러는 옵션, [ADR 0004](../../docs/adr/0004-debezium-outbox-relay.md)): 배포가 커넥터를 먼저 등록하고 서비스를 롤링한 뒤, 스케줄러가 남긴 행이 있으면 다시 보낸다(`outbox-relay.sh`, compose 의 `outbox-leftover-init`). 커넥터가 실패하면 `connect-watchdog` 이 30초 안에 다시 시작하고, 그래도 멈춰 있으면 `ConnectorStalled` 경보가 울린다. 그동안 WAL 이 쌓이는 것은 `ReplicationSlotLag` 가 본다. 사이트 설정에 `OUTBOX_RELAY_ENABLED=true` 를 넣고 배포하면 스케줄러로 돈다(이미 등록한 outbox 커넥터는 PROGRESS 7절 순서로 지운다)
- **배포 단위는 release/eks 의 release 커밋**: EKS 와 같은 커밋·같은 이미지별 태그. 바뀐 이미지만 태그가 바뀌므로 그 서비스만 바뀐다. 서버는 그 커밋을 checkout 해 compose 파일·deploy.sh 도 같은 커밋 것을 쓴다
- **사이트 설정은 Parameter Store**(user-data 아님): user-data 는 첫 부팅 한 번뿐이다. 도메인을 바꾸면 `terraform apply` 후 다시 배포하면 된다. 비밀값이 아니라 `String`
- **무중단 범위**: 안쪽 서비스 8개는 롤링(같은 서비스를 하나 더 띄워 healthy → 옛 것 `stop -t 40`, Spring graceful shutdown). Docker DNS 는 TTL 이 600초라, 서비스를 부르는 쪽의 DNS 캐시를 줄여 두었다(Gateway `GATEWAY_DNS_CACHE_MAX_TTL` 2초, 서비스 JVM `sun.net.inetaddr.ttl` 1초). 새 컨테이너는 포트를 열기 전부터 서비스 이름에 들어가는데, Gateway 는 연결이 거절된 주소를 건너 다음 주소로 붙는다. 서비스끼리 JDK HttpClient 로 부르는 곳(order → product 상품 조회)은 주소를 하나만 쓰므로, 연결이 거절됐을 때만 1.1초 간격으로 2번까지 이름을 다시 풀어 붙는다(`PRODUCT_CATALOG_CONNECT_RETRIES`·`PRODUCT_CATALOG_CONNECT_RETRY_INTERVAL`, ADR 0016). 타임아웃·5xx 는 다시 시도하지 않는다. 남는 틈: 옛 컨테이너가 내려가는 몇 초 동안 Gateway 가 옛 주소로 보낸 요청, 그리고 product 롤링 중 다시 시도해도 계속 새 주소가 잡히면(드묾) 그 주문·장바구니 조회는 503 이다. **Gateway·auth-service 도 롤링한다**([ADR 0046](../../docs/adr/0046-ec2-edge-rolling-port-pair.md)): ALB 에 미리 등록해 둔 호스트 포트 둘(8000·8001, 8086·8087)을 배포마다 번갈아 쓴다. 새 컨테이너에 ALB 헬스체크가 오는 것을 보고 15초 뒤 옛 것을 멈추고, 옛 것은 readiness 를 내린 채 15초 더 받다가 닫는다. ALB 가 새 포트를 보지 않으면 새 것을 지우고 배포가 실패한다(옛 것이 계속 받는다). 상시 인프라는 `restart: unless-stopped` 라 재부팅·중지 후 시작하면 Docker 가 다시 띄운다. Kafka 컨슈머는 잠깐 둘이 되어 리밸런스가 일어난다(at-least-once·멱등이라 안전, ADR 0006). **인프라(Postgres·Kafka·ES·관측성) 설정이 바뀌면 재생성이라 끊긴다.** 인스턴스가 하나라 인스턴스 장애·교체는 전체 중단(SPOF, 이중화·무중단은 EKS 쪽)
- **데이터는 루트 EBS**: Postgres·Kafka 등이 Docker 볼륨에 있다. 인스턴스가 교체되면 데이터가 사라지므로 Terraform 이 AMI·user-data 변경으로 인스턴스를 교체하지 않게 했다. 백업은 EBS 스냅샷(Data Lifecycle Manager)을 붙일 자리, 운영이면 RDS 등 관리형으로
- **NAT 는 선택**(`private_app`): EC2 가 밖으로 나가야 하는 곳(GHCR·GitHub·SSM·Debezium 플러그인)이 있어 private 이면 NAT 가 필요하다. 연습·비용 절약이면 public 서브넷 + 보안 그룹(ALB 에서 오는 8000·8001·8086·8087 만)
- **호스트 방식 + CloudFront 만, Caddy 없음**([ADR 0037](../../docs/adr/0037-ec2-host-mode.md)·[ADR 0042](../../docs/adr/0042-ec2-edge-single-cloudfront-no-caddy.md)): 화면은 S3, 백엔드 입구 둘은 ALB 규칙이 Host 로 나눈다. Caddy 가 하던 앞단 헤더 정리는 CloudFront Function 이 브라우저가 넣은 `X-Forwarded-Host`·`Prefix` 를 지우는 것으로, `X-Forwarded-For`·`Proto` 는 ALB 가 자기 값으로 쓴다(VPC 대역을 믿어 https 가 SAS·Gateway 까지 간다). auth-service 는 EC2 에서 `use-prefix` 를 꺼 `X-Forwarded-Prefix` 를 읽지 않는다. ALB 를 직접 부르면 이 정리를 건너뛰므로 ALB 잠금(`alb_cloudfront_only`)이 필수다
- **경보 문턱값은 운영 값**: Terraform `alert_profile`(기본 `prod`)이 사이트 설정 `ALERT_PROFILE` 로 간다. 시연용 짧은 값은 `demo`. 값 하나만 바꾸려면 `alert_overrides = { ALERT_CONSUMER_LAG = "5000" }`(이름은 `infra/prometheus/alert-profiles/*.env`) (ADR 0013 "경보 문턱값")
- **관측성은 같은 인스턴스**: Grafana 는 익명 관리자라 127.0.0.1 에만 열고 SSM 포트 포워딩으로 본다. Prometheus·Loki·Tempo 는 compose 네트워크 안에만. 경보는 위 "경보를 Discord 로" 를 켜면 채널로 간다
- **Terraform 상태는 로컬 파일**: 혼자 쓰는 연습용. 여럿이면 S3 backend(+ 잠금)로
