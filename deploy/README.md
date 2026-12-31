# k8s 배포 (후속 3)

로컬 개발은 지금처럼 `infra/docker-compose.yml` + `java -jar` 로 한다. 이 디렉터리는 같은 구성을 k8s 에 올리는 방법이다.
클러스터를 상시 띄우지 않고, PR 마다 CI(`.github/workflows/k8s.yml`)가 kind 에 올려 스모크를 돈다. EKS 에는 ArgoCD 를 설치하고 root Application 을 sync 해 실제로 뜨는 것까지 확인했다(상시 운영은 하지 않는다). EC2 한 대 배포(push 방식)는 [ec2/README.md](ec2/README.md).
운영 환경에서 구성 요소별로 무엇을 더 해야 안정적인지(이중화·저장소·경보)는 [docs/k8s-operations.md](../docs/k8s-operations.md).
로컬·compose·k8s·ArgoCD·EKS 가 각각 무엇을 읽어 어떻게 뜨는지, Helm 차트·values·ArgoCD Application 이 어떻게 이어지는지는 [docs/deployment-environments.md](../docs/deployment-environments.md).

| 경로 | 내용 |
|---|---|
| `docker/service.Dockerfile` | 백엔드 서비스 공용 이미지. bootJar 를 받아 Spring Boot 레이어로 풀어 실행(비 root) |
| `helm/commerce-saga/` | 차트 하나: Postgres(StatefulSet, 서비스별 DB·계정), Redis, Kafka(Strimzi `Kafka`·`KafkaNodePool`·`KafkaTopic`), 서비스 8개, 화면 |
| `ec2/` | k8s 없이 EC2 한 대에 compose 로: Terraform(VPC·ALB·NAT·IAM OIDC), GitHub Actions → SSM 배포, 앱 롤링 ([ec2/README.md](ec2/README.md)) |

## kind 에 올리기

필요: Docker, [kind](https://kind.sigs.k8s.io/), kubectl, Helm 4, JDK 25(Gradle 툴체인).

```bash
kind create cluster --name commerce-saga
scripts/k8s-deploy.sh            # 이미지 빌드 → kind 에 넣기 → Strimzi → 차트, 모두 준비될 때까지 기다림
scripts/k8s-port-forward.sh      # compose 때와 같은 로컬 포트 (8081~8086, gateway 8000, 화면 SPA 5173·5174(정적 파일만), Grafana 3030·Tempo 3210·Loki 3110·Prometheus 9091)
scripts/smoke-saga.sh            # 기존 스모크를 그대로
scripts/k8s-port-forward.sh stop
kind delete cluster --name commerce-saga
```

compose 로 띄운 서비스와 포트가 겹치므로 둘 중 하나만 띄운다.

## 결정 (K-1)

- **Kafka 버전**: Strimzi 1.3.1 이 지원하는 마지막 버전 4.3.2. 서비스의 클라이언트는 4.4.0(compose 브로커와 같음)이고 4.3 브로커와 호환된다
- **오퍼레이터는 Strimzi 하나**. Postgres·Redis 는 차트 안의 일반 StatefulSet·Deployment 로 둔다(compose 와 같은 단일 인스턴스). 운영이면 관리형 DB 나 오퍼레이터(CloudNativePG 등)로 바꿀 자리
- **설정은 application.yml 의 환경변수를 채우기만** 한다. 서비스마다 자기 DB 계정 Secret 만 받는다(다른 서비스 DB 비밀번호를 갖지 않음). 비밀번호는 로컬 개발용 값이고, EKS 는 파라미터 스토어에서 가져온다("EKS 비밀값")
- **Postgres 초기화 SQL** 은 `infra/postgres/init` 의 사본(`helm/commerce-saga/files`). Helm 은 차트 밖 파일을 읽지 못한다. CI 가 두 파일이 같은지 검사한다
- **relay**: K-1 은 스케줄러 relay 로 시작했고, K-2 부터 배포 기준인 Debezium(ADR 0004)이 기본이다(아래)
- **trace**: K-1 은 클러스터에 Tempo 가 없어 `TRACING_SAMPLING_PROBABILITY=0` 으로 시작했고, 지금은 차트가 관측성을 같이 올려 서비스가 trace·로그를 alloy 로 보낸다(아래 "관측성". 끄면 `observability.enabled=false`)
- **auth-service 서명 키**: Secret `auth-jwt-key`(`private.pem` PKCS#8, `kid`)를 읽기만 한다. 로컬 k8s 는 차트의 hook Job(Helm `pre-install,pre-upgrade` = Argo CD PreSync)이 없을 때만 한 번 만들고 그 뒤로는 그대로 둔다. Secret 은 차트에 없어 Argo CD 가 관리하지 않는다(일부러, sync 로 덮어쓰거나 지우지 않게). EKS 는 Job 없이 External Secrets 가 같은 이름의 Secret 을 만든다("EKS 비밀값"). 모든 Pod 가 같은 키라 `RollingUpdate`(`maxUnavailable: 0`)로 무중단 배포한다. Secret 을 지우면 다음 sync 때 새 키 → 그 전 access token 무효(refresh 로 복구). 확인: `kubectl -n commerce get secret auth-jwt-key -o jsonpath={.data.kid} | base64 -d` (ADR 0014 "auth-service 서명 키")
- **Gateway 클라이언트 인증 키**(후속 21-1, ADR 0033. 예전엔 OAuth 클라이언트 시크릿을 두 앱이 나눠 가졌다): Secret `gateway-client-key`(`private.pem` PKCS#8, `kid`)를 Gateway 만 마운트해 SAS 토큰 요청의 client_assertion 에 서명한다. auth-service 는 공개키를 `http://gateway:8000/bff/jwks` 에서 읽으므로 비밀값을 갖지 않는다. 서명 키와 같은 hook Job 이 없을 때만 만들고 Argo CD 가 관리하지 않는다. EKS 는 External Secrets 가 만든다. 개발용 키 파일은 끄므로(`GATEWAY_CLIENT_DEV_KEY_FILE=""`) Secret 이 없으면 Gateway 가 기동 실패한다. Secret 을 지우면 새 키가 생기고 Gateway 만 다시 띄우면 된다(auth-service 는 모르는 kid 면 JWKS 를 다시 읽는다)
- **Pod 종료**: 서비스·화면은 `preStop` 5초 대기(`sleep` 핸들러, k8s 1.30+) 뒤 SIGTERM, 유예 40초(`gracefulTermination`). 종료가 시작되면 Endpoints 에서 빠지는 것과 SIGTERM 이 동시라, 대기가 없으면 Gateway·Envoy 가 옛 주소를 지우기 전에 앱이 연결을 닫아 롤아웃 중 요청이 실패한다(Gateway 는 연결 타임아웃 30초 뒤 500). Spring 은 graceful shutdown(기본)으로 처리 중인 요청을 끝낸다
- **이미지**: kind 노드에 직접 넣는다(`kind load docker-image`). 레지스트리에 올리면 `image.registry` 만 채운다

## 결정 (K-2, Debezium)

- **Strimzi `KafkaConnect` 하나 + 서비스별 `KafkaConnector` 5개**(order·inventory·point·payment·auth). 커넥터 설정은 compose 의 `infra/connect/<서비스>-outbox.json` 과 같다(slot·publication 이름, Outbox Event Router, heartbeat). 서비스는 `OUTBOX_RELAY_ENABLED=false`
- **Connect 이미지** `docker/connect.Dockerfile`: Strimzi Kafka 이미지(1.3.1, Kafka 4.3.2) + Debezium Postgres 플러그인(compose 와 같은 버전·SHA-512). Strimzi 의 `build`(클러스터에서 빌드해 레지스트리에 올림)는 kind 에 레지스트리가 없어 쓰지 않는다
- **DB 비밀번호**: Connect 컨테이너가 각 서비스 DB Secret 을 env 로 받고, 커넥터는 `${env:<DB>_DB_PASSWORD}`(EnvVarConfigProvider)로 읽는다. 커넥터 CR 에 비밀번호를 쓰지 않는다
- **heartbeat 토픽**(`__debezium-heartbeat.<커넥터>`)은 브로커 자동 생성을 껐으므로 `KafkaTopic` 으로 만든다
- `debezium.enabled=false` 면 KafkaConnect 없이 서비스의 스케줄러 relay 로 돈다
- **`false` → `true` 로 바꾼 뒤에는 outbox 여섯 개가 0행인지 본다.** 값 하나가 커넥터와 서비스를 함께 바꾸므로, slot 이 생기기 전에 스케줄러가 못 보낸 행이 남을 수 있다. 커넥터는 스냅샷을 뜨지 않아(`snapshot.mode: no_data`, ADR 0004 위험 5) 그 행을 보내지 않는다. 남았으면 그 DB 에서 [`scripts/resend-leftover-outbox.sql`](../scripts/resend-leftover-outbox.sql) 을 돌린다(같은 id 로 다시 내보내 컨슈머가 거른다). compose 와 EC2 는 `outbox-leftover-init` 이 뜰 때마다 한다
- CI 확인: 커넥터 5개 Ready, 스모크 뒤 outbox 5개가 비어 있음(넣고 바로 지움), 활성 replication slot 5개

## 관측성 (Grafana·Tempo·Loki·Prometheus)

차트가 alloy·tempo·loki·prometheus·alertmanager·kafka-exporter·grafana 를 같이 올린다(`observability.enabled`, 기본 true, ADR 0014 "관측성"). 밖으로는 열지 않으니 `scripts/k8s-port-forward.sh` 로 연결해서 Grafana http://localhost:3030 → Explore(Tempo, span 의 Related logs → Loki) 또는 대시보드 commerce-saga 를 본다. 설정 파일은 `files/observability` 에 있는 `infra/` 의 사본이라, 바꿀 때는 `infra/` 를 고치고 복사한다(CI 가 diff 로 확인)

메트릭은 alloy 가 모두 긁어 Prometheus 로 보낸다(ADR 0013 "메트릭도 Alloy 로"). 서비스·kafka-exporter 에 더해 tempo·loki·prometheus·alloy 자신과, k8s 에서는 이 namespace 컨테이너의 메모리·limit·CPU(노드 kubelet, `kubernetes.alloy`)도 들어온다. 그래서 Prometheus 의 `/targets` 는 비어 있고, 수집 상태는 `up{job="services"}` 같은 쿼리나 `kubectl -n commerce port-forward svc/alloy 12346:12345` 뒤 Alloy UI 로 본다. 컨테이너가 limit 에 가까우면 `ContainerMemoryNearLimit`, alloy 가 멈추면 `MetricsPipelineDown` 경보가 뜬다. alloy 는 차트 기본 한 개라 멈추면 메트릭·trace·로그가 같이 빈다. EKS(`values-eks.yaml`)는 `observability.alloy.replicas: 2` 로 둘을 띄워 수집 대상을 나눠 긁고 하나가 빠지면 남은 쪽이 넘겨받으며, 하나가 빠진 채 5분이면 `CollectorPeerMissing` 경보가 뜬다(ADR 0041). 상태는 `kubectl -n commerce port-forward svc/alloy 12346:12345` 뒤 Alloy UI 의 Clustering 화면

### Loki·Tempo 를 S3 에 ([ADR 0040](../docs/adr/0040-observability-s3-storage.md))

기본은 emptyDir 이라 loki·tempo Pod 가 바뀌면 로그·trace 가 사라진다. `observability.storage.bucket` 을 주면 그 버킷의 `<prefix>loki/`·`<prefix>tempo/` 아래에 두고,
아직 안 올린 WAL 은 PVC(`loki-wal`·`tempo-wal`, `walStorage`)에 둔다. 보존은 Loki compactor 와 Tempo backend worker(로그 `observability.loki.retention` 14일, trace `observability.tempo.retention` 7일).

EKS 의 지금 구성은 아래 "EKS 저장소". 다른 버킷(예: `tfd-dev`)을 쓰려면:

1. IAM 역할을 만든다. 신뢰 정책은 IRSA(클러스터 OIDC 공급자, `system:serviceaccount:commerce:observability-storage`) 또는 EKS Pod Identity. 권한:
   ```json
   {"Version": "2012-10-17", "Statement": [
     {"Effect": "Allow", "Action": ["s3:GetObject", "s3:PutObject", "s3:DeleteObject"],
      "Resource": ["arn:aws:s3:::tfd-dev/eks-loki/*", "arn:aws:s3:::tfd-dev/eks-tempo/*"]},
     {"Effect": "Allow", "Action": "s3:ListBucket", "Resource": "arn:aws:s3:::tfd-dev"}]}
   ```
   목록에 접두사 조건을 걸지 않는다: 버킷 목록 권한이 없으면 S3 는 없는 객체 조회에 404 대신 403 을 내 Tempo 가 정상적인 "없음"을 권한 오류로 받는다
2. `values-eks.yaml` 의 `observability.storage` 를 채운다(`bucket`·`prefix`·`region`, IRSA 면 `serviceAccountAnnotations` 에 역할 ARN. Pod Identity 면 annotations 없이 `observability-storage` 에 연결)
3. main 에 머지 → ArgoCD 가 loki·tempo 를 다시 만든다. Grafana 에서 로그·trace 가 보이고 몇 시간 뒤 `aws s3 ls s3://tfd-dev/eks-loki/` 에 객체가 생기는지 본다

- **EC2 와 같은 버킷이면 `prefix` 를 꼭 다르게**: 두 Loki 가 같은 인덱스에 쓰고 두 compactor 가 서로의 데이터를 지운다. Loki 가 영문·숫자·대시만 받아 `eks/` 가 아니라 `eks-` 다
- 클러스터 안 RustFS 로도 된다(CI kind 가 이렇게 돈다): `endpoint: rustfs:9000`, `insecure: true`, `credentialsSecret: rustfs-credentials`, `createBucket: true`

### 경보 알림 (Alertmanager → Discord)

Prometheus 가 firing 경보를 alertmanager 로 보내고, alertmanager 가 심각도별로 묶어 Discord 웹훅으로 보낸다(ADR 0013 "경보 전달"). critical 은 바로·30분마다 다시, warning 은 2분 모았다가 보내고, 풀리면 `[RESOLVED]` 를 보낸다. 웹훅 URL 은 비밀값이라 차트·Git 에 넣지 않고 Secret 으로 만든다. Secret 이 없으면 null receiver 로 떠서 경보는 alertmanager UI 에서만 보인다

```bash
# Discord 채널 → 설정 → 연동 → 웹후크 → URL 복사
kubectl -n commerce create secret generic alertmanager-discord --from-literal=webhook-url='https://discord.com/api/webhooks/…'
kubectl -n commerce rollout restart deploy/alertmanager      # URL 은 기동 때 읽는다
kubectl -n commerce logs deploy/alertmanager | head -1       # "Discord 웹훅으로 보낸다"
```

경보 문턱값은 `values-eks.yaml` 에서 운영 값(`observability.alerts.profile: prod`)이다. 차트 기본은 시연용 짧은 값(`demo`)이다. 값 하나만 바꾸려면 `observability.alerts.overrides` 에 프로필 파일(`files/observability/alert-profiles/*.env`)과 같은 이름으로 준다(예: `ALERT_CONSUMER_LAG: "5000"`). 확인은 `kubectl -n commerce logs deploy/prometheus | head -1` 의 "경보 문턱값 프로필 prod" (ADR 0013 "경보 문턱값").

Secret 이름·키는 `observability.alertmanager.discordWebhookSecret` 으로 바꾼다. ArgoCD 는 이 Secret 을 관리하지 않으므로(차트에 없음) 직접 만든 것이 sync 로 지워지지 않는다. 테스트 경보는 `scripts/k8s-port-forward.sh` 뒤 `curl -X POST localhost:9095/api/v2/alerts -H 'Content-Type: application/json' -d '[{"labels":{"alertname":"Test","severity":"critical"},"annotations":{"summary":"테스트"}}]'`. compose 는 `DISCORD_WEBHOOK_URL` 을 셸에서 export 하거나 `infra/.env` 에 두고 `docker compose -f infra/docker-compose.yml up -d alertmanager`

서비스의 trace·로그에는 `service.name`(= `spring.application.name`) 말고도 OTel 표준 resource 속성이 붙는다: `service.namespace`, `service.version`(이미지 태그), `deployment.environment.name`(`observability.environment`, 기본 `local`, EKS 는 `eks`), `service.instance.id`·`k8s.pod.name`·`k8s.node.name`·`k8s.namespace.name`. 파드 값은 Downward API 로 넣은 `OTEL_RESOURCE_ATTRIBUTES` 를 Spring Boot 가 읽는다(`templates/services.yaml`). replica 가 여럿이어도 어느 파드·노드의 trace·로그인지 보인다

## 토스 테스트 결제 ([ADR 0043](../docs/adr/0043-toss-payments-test-integration.md))

기본은 가짜 PG 다. 토스로 바꾸려면 `values-eks.yaml` 의 `commerceValues.payment` 에 `gateway: toss` 와 클라이언트 키(공개 값)를 넣고, 비밀 키는 차트·Git 에 넣지 않고 Secret 으로 만든다. 토스페이먼츠 개발자센터 → API 키의 테스트 키 한 세트: API 개별 연동 키 `test_ck_…`·`test_sk_…`(화면은 결제창, 가입만으로 받음) 또는 결제위젯 연동 키 `test_gck_…`·`test_gsk_…`(화면은 결제위젯, 전자결제 신청 뒤). 화면은 클라이언트 키 접두사로 고른다. 라이브 키는 차트가 렌더링을 거절한다. Secret 이 없으면 payment-service Pod 가 `CreateContainerConfigError` 로 뜨지 않는다: Secret 을 먼저 만들고 values 를 바꾼다

```bash
read -rs TOSS_SECRET_KEY   # test_sk_... (위젯이면 test_gsk_...) 붙여 넣고 Enter (셸 기록·화면에 남지 않게)
kubectl -n commerce create secret generic toss-payments --from-literal=secret-key="$TOSS_SECRET_KEY"
unset TOSS_SECRET_KEY
# 키를 바꿀 때: 같은 명령에 --dry-run=client -o yaml | kubectl apply -f - 뒤 kubectl -n commerce rollout restart deploy/payment-service
```

되돌리기(`gateway: fake`)는 진행 중인 주문이 없을 때 한다. 토스로 승인된 주문의 취소·환불이 가짜 PG 로 가서 토스에서는 취소되지 않는다

## EKS 저장소 (S3)

EKS 는 상품 이미지(`products/`)와 Loki·Tempo(`eks-loki/`·`eks-tempo/`)를 버킷 하나에 둔다(`values-eks.yaml` 의 `productImages`·`observability.storage`). 액세스 키가 없다: 서비스마다 IAM 역할을 연결하고(EKS Pod Identity) 자기 폴더만 읽고 쓴다. **ArgoCD 로 앱을 올리기 전에** 한다(버킷이나 역할이 없으면 Loki·Tempo 가 뜨지 않고 이미지가 보이지 않는다)

1. 클러스터와 같은 리전에 비공개 버킷을 만든다. 이름은 전 세계에서 하나뿐이라 이미 쓰이고 있으면 `values-eks.yaml` 의 두 곳을 바꾼다
2. 역할 두 개. 신뢰 대상은 EKS Pod Identity(`pods.eks.amazonaws.com`, `sts:AssumeRole`·`sts:TagSession`)

   | 역할 | ServiceAccount | 객체 권한 | 폴더 |
   |---|---|---|---|
   | `orderly-images` | `product-service` | `s3:GetObject`·`s3:PutObject` | `products/*` |
   | `orderly-observability` | `observability-storage` | `s3:GetObject`·`s3:PutObject`·`s3:DeleteObject` | `eks-loki/*`·`eks-tempo/*` |

   둘 다 버킷에 `s3:ListBucket` 도 준다(없으면 S3 가 없는 객체에 404 대신 403 을 낸다)
3. 연결은 아래 이메일 인증과 같이 `aws eks create-pod-identity-association` 으로 ServiceAccount 마다 한 번

버킷은 클러스터를 지워도 남는다. 다만 상품 DB 는 클러스터 안에 있어 새 클러스터에는 시드 상품만 있고, 전에 올린 이미지는 파일로만 남는다

## EKS 비밀값 (파라미터 스토어, [ADR 0065](../docs/adr/0065-eks-external-secrets.md))

EKS 의 비밀값(DB 비밀번호 9개, 로그인 서명 키, Gateway 클라이언트 키, 첫 관리자 비밀번호)은 Git 에 없다. AWS 파라미터 스토어의 `/orderly/eks/` 아래에 두면 External Secrets Operator(ESO)가 읽어 차트가 쓰는 Secret 을 만든다. 일반 설정은 그대로 `values-eks.yaml` 에 둔다. 로컬·kind 는 이 기능을 끄고 차트의 개발용 값을 쓴다. **ArgoCD 로 앱을 올리기 전에** 아래를 한 번 한다. 파라미터는 클러스터를 지워도 남아 다음 클러스터가 그대로 읽는다

| 파라미터 (`/orderly/eks/` 아래) | Secret | 값 |
|---|---|---|
| `db/postgres-password` | `commerce-postgres` | 무작위 |
| `db/<db>-password` (auth·coupon·inventory·notification·order·payment·point·product) | `<서비스>-db` | 무작위 |
| `auth-jwt-key`, `gateway-client-key` | 같은 이름 | RSA 2048 PKCS#8. `kid` 는 키의 해시로 정한다 |
| `auth/bootstrap-admin-password` | `auth-bootstrap-admin` (키 `password`) | 직접 정한다. auth-service 가 읽어 첫 관리자를 만든다([ADR 0066](../docs/adr/0066-super-admin.md)) |

1. **값 넣기** (Windows PowerShell, 저장소 폴더에서). 표준 등급 SecureString 이라 무료다. 없는 것만 만들고 이미 있으면 건드리지 않는다. 값은 화면에 나오지 않고, 관리자 비밀번호만 두 번 묻는다. aws·helm·Git 이 있어야 한다
   ```powershell
   powershell -ExecutionPolicy Bypass -File scripts\eks-secrets.ps1 -AwsProfile personal
   ```
2. **역할과 연결은 Terraform 이 만든다**([eks/README.md](eks/README.md)). 손으로 만들지 않는다. `eks/base` 가 역할 `orderly-external-secrets`(`/orderly/eks/` 의 `ssm:GetParameter` 만), `eks/infra` 가 ServiceAccount `commerce/external-secrets` 와의 연결
   - KMS 권한은 따로 없어도 된다. 기본 키(`aws/ssm`)는 계정 안의 주체가 파라미터 스토어를 거쳐 푸는 것을 허용한다. 직접 만든 KMS 키로 바꾸면 그 키의 `kms:Decrypt` 를 더한다
   - Terraform 으로 켜지 않은 클러스터면 `eks/base` 만 apply 하고 연결은 `aws eks create-pod-identity-association` 으로 한다. 없으면 `scripts/eks-argocd.sh` 가 먼저 멈춘다

- **확인**: `kubectl -n commerce get externalsecret` 이 모두 `SecretSynced`. 아니면 `kubectl -n commerce describe externalsecret <이름>` 에 이유가 있다(권한이 없거나 파라미터가 없음)
- **순서**: ExternalSecret 이 모두 준비된 뒤에 앱 Pod 가 뜬다(ArgoCD sync wave). 첫 관리자 비밀번호처럼 Pod 가 뜰 때 한 번만 읽는 값을 나중에 바꿨거나 손으로 다시 만들었으면 다시 띄운다
  ```bash
  kubectl -n commerce get externalsecret auth-bootstrap-admin   # READY 가 True
  kubectl -n commerce rollout restart deploy/auth-service
  ```
- **서비스 DB 비밀번호 바꾸기**: 파라미터를 바꾸고(`aws ssm put-parameter --overwrite`) → `kubectl -n commerce annotate externalsecret --all force-sync=$(date +%s) --overwrite` → ArgoCD 에서 commerce-saga 를 Sync(초기화 Job 이 DB 계정에 새 비밀번호를 넣는다) → 그 서비스와 Kafka Connect 를 다시 띄운다
- **`db/postgres-password` 바꾸기**: 파라미터를 바꾸고 force-sync 한 뒤 `kubectl -n commerce rollout restart statefulset/postgres`. Postgres 가 뜰 때 이 값으로 맞춘다. 개발용 비밀번호를 쓰던 DB 를 그대로 두고 올릴 때도 같은 방식으로 바뀐다
- **서명 키 바꾸기**: 파라미터를 바꾸고 force-sync 한 뒤 auth-service(또는 gateway)를 다시 띄운다. 서명 키를 바꾸면 그 전 access token 은 무효다(refresh 로 다시 받는다)

## EKS 이메일 인증 (SES, [ADR 0044](../docs/adr/0044-social-login-email-verification.md))

EKS 는 가입 이메일 인증을 켜고 SES 로 보낸다(EC2 운영은 Resend). 비밀 키가 없다: auth-service 의 ServiceAccount 에 IAM 역할을 연결한다(EKS Pod Identity). **ArgoCD 로 앱을 올리기 전에** 한다. 역할은 Pod 가 만들어질 때 붙으므로 나중에 연결했으면 `kubectl -n commerce rollout restart deploy/auth-service`

1. 클러스터와 같은 계정의 SES(`values-eks.yaml` 의 `MAIL_SES_REGION`)에 `klmin.dev` identity 를 만들고 DKIM 레코드를 DNS 에 넣는다. 샌드박스면 메일을 받을 주소도 identity 로 확인한다. 확인하지 않은 주소로는 가입할 수 없다(샌드박스 해제는 계정 전체의 심사)
2. 역할 `orderly-ses`: 신뢰 대상은 EKS Pod Identity(`pods.eks.amazonaws.com`, `sts:AssumeRole`·`sts:TagSession`), 권한은 보내는 주소 하나
   ```json
   {"Version": "2012-10-17", "Statement": [
     {"Effect": "Allow", "Action": "ses:SendEmail",
      "Resource": "arn:aws:ses:<리전>:<계정>:identity/*",
      "Condition": {"StringEquals": {"ses:FromAddress": "no-reply@klmin.dev"}}}]}
   ```
   SES identity 에 기본 구성 세트(default configuration set)가 붙어 있으면 그 세트의 권한도 있어야 한다(없으면 발송이 403). Resource 를 배열로 바꿔 `arn:aws:ses:<리전>:<계정>:configuration-set/<이름>` 을 더한다.
   Resource 를 `identity/klmin.dev` 로 좁히면 샌드박스에서 받는 주소의 identity 때문에 거부될 수 있어 `*` 로 두고, 보내는 주소는 Condition 으로 막는다
3. 연결 (`eks-pod-identity-agent` add-on 이 있어야 한다)
   ```bash
   aws eks create-pod-identity-association --cluster-name <클러스터> --namespace commerce \
     --service-account auth-service --role-arn arn:aws:iam::<계정>:role/orderly-ses
   ```

## ArgoCD 로 올리기 (K-3, GitOps)

`deploy/argocd/root.yaml`(app-of-apps) 하나만 apply 하면 ArgoCD 가 Git 에서 나머지를 가져와 맞춘다.

| Application | 무엇 | wave |
|---|---|---|
| `commerce-saga-root` | `deploy/argocd/apps` 차트. 아래 Application 들과 OCI Helm 저장소 Secret 을 만든다 | |
| `strimzi` | Strimzi 오퍼레이터(OCI `quay.io/strimzi-helm`) | -2 |
| `external-secrets` | External Secrets Operator. EKS 만 (`values-eks.yaml`) | -2 |
| `envoy-gateway` | Envoy Gateway(OCI `docker.io/envoyproxy/gateway-helm`, Gateway API CRD 포함) | -2 |
| `commerce-saga` | `deploy/helm/commerce-saga` 를 같은 커밋에서, `edge.enabled=true` | 0 |

```bash
kind create cluster --name commerce-saga
REVISION=<push 된 커밋 또는 브랜치> scripts/k8s-argocd.sh   # 이미지 → kind, ArgoCD 설치, root apply, Synced·Healthy 대기
kubectl -n envoy-gateway-system port-forward svc/$(kubectl -n envoy-gateway-system get svc \
  -l gateway.envoyproxy.io/owning-gateway-name=commerce-edge -o jsonpath='{.items[0].metadata.name}') 80:80   # 80 은 관리자 권한(sudo)
# 화면: http://localhost (사용자), /admin/ (관리자), /auth/ (로그인). argocd/apps/values.yaml 이 경로 방식·이 주소로 둔다.
# 80 이 아닌 포트로 열면 로그인 뒤 SAS 가 돌려보내는 주소에서 포트가 빠진다(X-Forwarded-Proto 만 오면 Spring 이 기본 포트로 본다) → 80 으로 연다
```

## 결정 (K-3)

- **GitOps 는 app-of-apps**. 자식 Application 은 작은 Helm 차트(`argocd/apps`)라 `revision` 하나로 모든 자식이 같은 커밋을 본다(CI 는 PR 커밋을 넣는다). 자식 순서는 sync-wave(플랫폼 먼저), CRD 가 아직 없을 때는 `SkipDryRunOnMissingResource` + 재시도
- **edge = Gateway API(`Gateway`·`HTTPRoute`), 구현은 Envoy Gateway**. ingress-nginx 는 2026년에 은퇴해 Ingress 대신 k8s 표준 다음 API 를 쓴다. **화면 SPA·Spring Gateway(BFF)·SAS 의 정해진 경로만 연다**(설계 문서 7-1, ADR 0017). 서비스·DB·Kafka·Redis 는 내부망. 두 방식 `edge.mode`: `host`(화면마다 호스트 `edge.host.web·admin·auth`) / `path`(주소 하나 `edge.path.url` 에 `/`·`/admin/`·`/auth/`). 공개 주소로 SAS issuer·redirect URI·로그아웃 뒤 주소·쿠키 Secure 를 차트가 만든다(후속 5-3b)
- Envoy 의 Service 타입은 값(`edge.serviceType`). kind 는 LoadBalancer 가 없어 ClusterIP, 클라우드는 LoadBalancer
- 이미지는 여전히 `kind load`(레지스트리 없음). 레지스트리에 올리면 ArgoCD 만으로 끝난다
- CI `k8s` 워크플로의 `argocd` 잡이 Synced·Healthy, edge(경로 방식)로 화면·SAS·BFF 로그인 한 바퀴(`scripts/smoke-bff-login.sh`), 시나리오 0·1 을 확인한다

## EKS 에 올리기 (K-4, GHCR + ArgoCD GitOps)

클러스터가 없으면 [eks/README.md](eks/README.md) 의 명령 하나로 클러스터부터 앱·앞단까지 켠다. 아래는 이미 있는 클러스터에 올리는 방법과 구성 설명이다. CI 는 이미지만 GHCR 에 올리고, 클러스터 안의 ArgoCD 가 Git 을 보고 가져간다(CI 에 클러스터 권한 없음).

### 배포 흐름 (GitOps: CI 는 밀지 않고 ArgoCD 가 끌어간다)

```mermaid
flowchart LR
  pr["PR"] --> ci["ci.yml<br/>바뀐 부분만 검사<br/>(이미지 안 올림)"] --> merge["main 머지<br/>(ci-passed 필수)"]
  merge --> mainci["main CI"]
  mainci --> release["release.yml<br/>① 마지막 배포 이후 main CI 통과 확인<br/>② 바뀐 이미지만 빌드 (amd64·arm64)"]
  release -->|"push 이름:커밋 해시"| ghcr[("GHCR<br/>ghcr.io/klmin/commerce-saga/*<br/>public")]
  release -->|"release 커밋<br/>(main 커밋 + release-tags.yaml)"| rel[("release/eks 브랜치")]

  subgraph EKS["EKS 클러스터 · ns argocd"]
    root["root Application<br/>eks/root.yaml + values-eks.yaml<br/>자동 sync · prune · selfHeal"]
    w3["wave -3: Helm 저장소 등록 (OCI)"]
    w2["wave -2: strimzi · external-secrets 오퍼레이터"]
    w0["wave 0: commerce-saga 차트<br/>태그가 바뀐 Deployment 만 롤링"]
    root --> w3 --> w2 --> w0
  end

  rel -->|"ArgoCD 가 감시하고 끌어감 (pull)"| root
  ghcr -->|"노드가 이미지 pull"| w0
  root -.->|"ArgoCD Notifications: 배포 완료·sync 실패·Degraded"| discord["Discord"]
```

### 클러스터 안 구성 (`values-eks.yaml`, 호스트 방식)

```mermaid
flowchart TB
  user["사용자 브라우저"]

  subgraph AWS["AWS (클러스터는 저장소 밖에서 준비)"]
    cf["CloudFront<br/>app-eks · admin-eks · auth-eks"]
    s3screens[("S3 화면 파일<br/>web · admin · auth")]
    s3data[("S3 상품 이미지 · 로그 · trace")]
    lb["ALB (프라이빗)<br/>VPC 오리진으로만 부른다"]

    subgraph EKS["EKS 클러스터 (노드 amd64·arm64, EBS CSI)"]
      lbc["AWS Load Balancer Controller<br/>ns: kube-system"]

      subgraph NS_ARGO["ns: argocd"]
        argo["ArgoCD<br/>root + 자식 Application"]
      end

      subgraph NS_APP["ns: commerce (commerce-saga 차트)"]
        ing["Ingress commerce-edge"]
        gw["gateway<br/>SCG · BFF 세션 · rate limit"]
        sas["auth-service (SAS)<br/>서명 키 Secret auth-jwt-key"]
        svcs["서비스 7개 Deployment<br/>product · search · order · inventory<br/>point · payment · notification"]

        subgraph STATE["상태 저장 · PVC = EBS"]
          pg[("Postgres<br/>StatefulSet")]
          kafka[("Kafka<br/>Strimzi KafkaNodePool")]
          es[("Elasticsearch<br/>StatefulSet")]
        end
        redis[("Redis")]
        connect["Kafka Connect + Debezium<br/>Strimzi KafkaConnect·KafkaConnector"]
        strimzi["Strimzi 오퍼레이터"]
        obs["관측성 (loki·tempo 는 S3)<br/>alloy · tempo · loki · prometheus<br/>alertmanager · grafana"]
      end
    end
  end

  ghcr[("GHCR")]
  git[("GitHub release/eks")]

  user --> cf
  cf -->|"화면"| s3screens
  cf -->|"서버 경로"| lb
  lbc -.->|"만든다"| lb
  ing -.->|"규칙"| lbc
  lb -->|"/api/* · 로그인 콜백 · /logout"| gw
  lb -->|"auth-eks 의 SAS 경로"| sas
  gw -->|"서비스 이름:포트"| svcs
  gw -->|"토큰 교환 · JWKS"| sas
  gw --> redis
  sas --> pg
  sas --> redis
  svcs -->|"DB · outbox"| pg
  svcs -->|"사가 이벤트"| kafka
  svcs -->|"검색 (search)"| es
  svcs -->|"상품 이미지 (product)"| s3data
  obs --> s3data
  pg -->|"WAL → outbox·상품 CDC"| connect --> kafka
  strimzi -.->|"관리"| kafka
  strimzi -.->|"관리"| connect
  svcs -.->|"OTLP trace·로그 · 메트릭"| obs
  argo -->|"Git 끌어감"| git
  argo -.->|"sync (매니페스트 적용)"| NS_APP
  EKS -.->|"우리 이미지 pull (서비스·connect)"| ghcr
```

| 구분 | EC2 (`deploy/ec2`) | EKS (여기) |
|---|---|---|
| 배포 방식 | CI 가 SSM 으로 서버에 명령을 밀어 넣는다 (push) | ArgoCD 가 클러스터 안에서 `release/eks` 를 끌어간다 (pull). CI 에 클러스터 권한 없음 |
| 입구 | CloudFront → 화면 S3, 서버 경로 ALB(퍼블릭, CloudFront 만 통과) | CloudFront → 화면 S3, 서버 경로 ALB(프라이빗, VPC 오리진) |
| 무중단 | 같은 서비스 컨테이너를 하나 더 띄우는 스크립트 롤링 | Deployment RollingUpdate (readiness probe 로 준비된 Pod 에만 트래픽) |
| 상태 저장 | 인스턴스 루트 EBS 의 Docker 볼륨 | StatefulSet PVC (EBS) |
| 인프라 준비 | Terraform 으로 VPC 부터 전부 | Terraform 으로 켜고 끈다 ([eks/README.md](eks/README.md)). 이미 있는 클러스터에도 올릴 수 있다 |

그림 읽는 법: GHCR 에서는 우리 이미지(서비스·connect)만 받고, Postgres·Redis·Elasticsearch·관측성은 각 공개 레지스트리(Docker Hub·elastic 등) 이미지다. 서비스 중 search-service 는 DB 가 없고 product 의 상품 CDC 를 Kafka 로 받아 Elasticsearch 에 색인한다. outbox 를 쓰는 곳은 auth·order·inventory·point·payment 다 (`values.yaml` 의 `services.*.outbox`·`cdc`).

### 텍스트로 보면

배포 흐름

```
1. PR 생성·push
   → ci.yml: 바뀐 부분만 검사 (이미지는 올리지 않음). ci-passed 가 통과해야 머지 가능
2. main 머지 → main CI → release.yml
   2-1. 마지막 배포 이후 main 커밋들의 CI 가 모두 통과했는지 확인 (실패·취소면 중단, 이미지도 안 만듦)
   2-2. 마지막 배포 커밋과 비교해 바뀐 이미지만 빌드 (amd64·arm64) → GHCR push (태그 = 그 main 커밋 해시)
   2-3. release/eks 에 release 커밋 (그 main 커밋 + release-tags.yaml: 이미지별 태그)
3. 클러스터 안 ArgoCD 의 root Application 이 release/eks 를 감시하다 끌어간다 (pull, 자동 sync·prune·selfHeal)
   wave -3  Helm 저장소 등록 (OCI)
   wave -2  Strimzi·External Secrets 오퍼레이터
   wave  0  commerce-saga 차트 → 태그가 바뀐 Deployment 만 RollingUpdate (readiness 통과한 Pod 에만 트래픽)
   노드는 GHCR 에서 우리 이미지를, 공개 레지스트리에서 인프라 이미지를 받는다
4. 결과: ArgoCD Notifications → Discord (배포 완료 · sync 실패 · Degraded)
롤백: release/eks 를 옛 release 커밋으로 되돌리면 ArgoCD 가 그 상태로 맞춘다
```

요청 흐름 (호스트 방식)

```
브라우저
 → CloudFront (443, us-east-1 ACM 인증서)
    ├ 화면                               → S3 (비공개, OAC)
    └ 서버 경로                          → ALB (프라이빗, VPC 오리진, 443)
        ├ auth-eks 의 SAS 경로           → auth-service → Postgres · Redis
        └ app-eks·admin-eks 의 /api/* 등 → gateway (BFF 세션·rate limit: Redis)
                                            ├ 토큰 교환·JWKS → auth-service
                                            └ 서비스 이름:포트 → 서비스 7개
서비스 7개
 ├ Postgres        DB · outbox (search 제외)
 ├ Kafka           사가 이벤트 (Strimzi)
 ├ Elasticsearch   search-service 색인·검색
 └ S3              product-service 상품 이미지
Postgres WAL → Kafka Connect + Debezium → Kafka   (outbox 이벤트 · product 테이블 CDC)
모든 서비스 → OTLP → alloy → tempo(trace) · loki(로그) · prometheus(메트릭) → grafana
```

| 파일 | 내용 |
|---|---|
| `.github/workflows/release.yml` | main push(문서만 바뀐 커밋 제외)·수동 실행(`all`: 전부 다시 빌드). `ghcr.io/klmin/commerce-saga/<이름>:<커밋 해시>` |
| `scripts/release-ci-gate.sh` | release 첫 잡. 마지막 배포 이후 main CI 가 통과해야 넘어감(워크플로마다 가장 최근 커밋의 실행, backend 는 커밋마다), 실패·취소면 배포 중단(backend 를 뒤 커밋이 고쳤으면 수동 실행 `ci_from`) |
| `scripts/release-plan.sh` | release 가 부른다. 마지막 배포 커밋과 비교해 바뀐 이미지를 고르고 `release-tags.yaml` 을 만든다 ([docs/ci-cd.md](../docs/ci-cd.md) "배포") |
| `argocd/eks/root.yaml` | EKS 용 root. `release/eks` 를 보고 `values-eks.yaml` 을 값으로 쓴다. 이미지별 태그 `release-tags.yaml`(release/eks 에만 있음)은 apps 차트가 `.Files` 로 읽는다(root 는 바꾸지 않음) |
| `argocd/apps/values-eks.yaml` | GHCR, 프라이빗 ALB, S3, StorageClass, edge 호스트 방식(`app-eks`·`admin-eks`·`auth-eks.klmin.dev`) |
| `eks/base`·`eks/infra`·`eks/cdn` | 남는 버킷·역할 / VPC·클러스터 / 앞단 CloudFront (Terraform). **명령 하나로 켜고 끄기: [eks/README.md](eks/README.md)** |
| `scripts/eks-argocd.sh` | 처음 한 번: AWS Load Balancer Controller·ArgoCD 설치 → root apply → Synced·Healthy 대기. `ARGOCD_DISCORD_WEBHOOK` 을 주면 sync 결과 Discord 알림도 켠다 |
| `argocd/values.yaml` | ArgoCD 자체의 설정(repo-server 의 CPU 요청·프로브). kind 와 EKS 설치 스크립트가 같이 쓴다 |
| `argocd/notifications.yaml` | ArgoCD Notifications(배포 완료·sync 실패·Degraded → Discord) 값. 웹훅 URL 은 클러스터 Secret 에만 ([docs/ci-cd.md](../docs/ci-cd.md) "EKS 배포 결과") |

### 처음 한 번

1. main 에 머지(또는 Actions 에서 `release` 수동 실행) → GHCR 에 패키지 11개(서비스 9 + 화면 `web`·`admin` + connect, 옛 `frontend` 는 더 쓰지 않음), `release/eks` 브랜치가 생긴다
2. GHCR 패키지를 **public** 으로: GitHub → 프로필 → Packages → `commerce-saga/<이름>` → Package settings → Change visibility. 11개 모두 (private 이면 노드가 이미지를 못 받아 `ImagePullBackOff`)
3. 클러스터 준비 확인
   - 노드는 amd64(x86)·arm64(Graviton) 둘 다 된다. 이미지가 멀티 아키텍처라 노드가 자기 CPU 에 맞는 쪽을 받는다
   - **EBS CSI 드라이버** add-on 과 기본 StorageClass (`kubectl get sc` 에 `(default)`). 기본이 없으면 `values-eks.yaml` 의 `storageClass` 를 채운다
   - 노드 여유: Pod 약 26개(Argo CD 포함 약 31개). 요청 합계 CPU 약 2.3 코어, 메모리 약 8.5Gi, 실제 사용은 약 10Gi (서비스 10개 JVM + Kafka + Connect + Elasticsearch + 관측성). t3.large(8GiB, Pod 35개) 2대면 여유가 있다. t3.medium 은 Pod 수(17개)·메모리가 모자란다
   - **ACM 인증서** `*.klmin.dev` 두 장: 클러스터 리전(ALB)과 `us-east-1`(CloudFront). DNS 검증 레코드는 같다
   - **서브넷**: 프라이빗 서브넷 2개(가용 영역 2개)에 태그 `kubernetes.io/role/internal-elb=1`. ALB 가 들어간다
   - **AWS Load Balancer Controller 역할**: [정책 v3.8.0](https://raw.githubusercontent.com/kubernetes-sigs/aws-load-balancer-controller/v3.8.0/docs/install/iam_policy.json)을 가진 역할을 만들어 ServiceAccount `kube-system/aws-load-balancer-controller` 에 Pod Identity 로 연결한다. 컨트롤러는 스크립트가 설치한다
   - **비밀값**: 위 "EKS 비밀값" 의 파라미터·역할·연결. 빠지면 스크립트가 먼저 멈추고 무엇이 없는지 알려 준다
4. `aws eks update-kubeconfig --name <클러스터> --region <리전>` 후 `EDGE_CERTIFICATE_ARN=<인증서 ARN> scripts/eks-argocd.sh`
   - sync 결과를 Discord 로 받으려면: `read -rs ARGOCD_DISCORD_WEBHOOK && export ARGOCD_DISCORD_WEBHOOK && scripts/eks-argocd.sh` (이미 설치된 클러스터에 다시 돌려도 된다)
5. **앞단**: [eks/cdn/README.md](eks/cdn/README.md) 순서로 CloudFront 를 만들고 화면 파일을 올린 뒤 `app-eks`·`admin-eks`·`auth-eks.klmin.dev` CNAME 을 CloudFront 로 건다
   - 화면: `https://app-eks.klmin.dev`(사용자), `https://admin-eks.klmin.dev`(관리자)
   - 다른 도메인이면 `values-eks.yaml` 의 `edge.host.*` 와 `eks/cdn` 의 `domains` 를 함께 바꾼다. 로그인(SAS·BFF)이 이 주소로 issuer·redirect URI 를 만든다

그 뒤로는 머지만 하면 된다. 바뀐 서비스만 새 이미지로 롤링된다(화면 파일만 `eks/cdn` 2번을 다시 한다). 롤백은 `git log --first-parent origin/release/eks` 에서 옛 release 커밋을 골라 `git push origin <옛 release 커밋>:refs/heads/release/eks --force` (그 커밋의 이미지가 GHCR 에 있다).

### 결정 (K-4)

- **레지스트리는 GHCR**: 저장소와 같은 곳, Actions 의 기본 `GITHUB_TOKEN` 으로 push. AWS IAM·OIDC 설정이 없다. public 패키지라 pull secret 도 없다
- **태그는 main 이 아니라 배포 브랜치에 커밋한다**: main 은 PR 로만 바뀌어(ruleset) 봇 커밋이 어렵다. 대신 release 워크플로가 이미지가 다 올라간 뒤에만 `release/eks` 에 release 커밋(main 커밋 + 이미지별 태그 `release-tags.yaml`)을 얹는다. Git 의 `release/eks` 가 곧 "지금 배포된 것"이다. 처음(K-4)에는 태그 = ArgoCD 가 sync 하는 커밋 해시 하나였는데, 서비스 하나만 바뀌어도 전부 롤링돼서 이미지별 태그로 바꿨다 (ADR 0014 "바뀐 서비스만 배포")
- **개발용 시드 사용자 없음**: `AUTH_FLYWAY_LOCATIONS=classpath:db/migration`. 앱과 차트의 기본값도 시드 없음이고, kind 만 `values-kind.yaml`(앱 차트·apps 차트에 하나씩)로 켠다. 공개된 admin 비밀번호로 누구나 관리자(결제 장애 주입)가 되지 않게. 사용자는 회원가입, 첫 관리자는 Secret `auth-bootstrap-admin`(키 `password`)이 있으면 `AUTH_BOOTSTRAP_ADMIN_LOGIN_ID`(EKS 는 `orderly_owner`)로 저절로 만들어진다 ([ADR 0066](../docs/adr/0066-super-admin.md))
- **입구는 CloudFront + 프라이빗 ALB**(`edge.type: alb`): EC2 와 같은 구성으로 화면은 S3 에서 내고(nginx Pod 없음) 서버 경로만 클러스터로 들어온다. ALB 를 인터넷에 열지 않아 CloudFront 를 거치지 않는 길이 없다. ALB 는 HTTPS 로 받는다: HTTP 로 받으면 `X-Forwarded-Proto` 가 http 가 돼 로그인 뒤 http 주소로 돌아간다. 인증서 ARN 은 계정마다 달라 Git 에 두지 않고 root 의 parameter 로 넣는다. Envoy Gateway 는 kind·로컬에서만 쓴다
- DB·Redis·Kafka 는 kind 와 같이 클러스터 안 단일 인스턴스(EBS PVC). 운영이면 RDS(logical replication)·ElastiCache·MSK 로 바꿀 자리
