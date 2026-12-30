# ADR 0014. k8s 배포: Helm 차트 하나, Kafka 는 Strimzi, relay 는 Strimzi KafkaConnect 의 Debezium, GitOps 는 ArgoCD, edge 는 Gateway API, 검증은 CI 의 kind

- 상태: 채택 (후속 3 K-1·K-2·K-3)
- 날짜: 2026-11-24

## 배경

1~3단계와 후속 1·2 는 docker-compose + `java -jar` 로 돌렸다. 후속 3 은 같은 구성을 k8s 에 올린다. 브리프 5절이 정한 범위는 "Helm, Strimzi, ArgoCD, 클러스터를 상시 띄우지 않고 CI 에서 kind 로 검증"이다. 정할 것은 다음과 같다.

- 이미지: 서비스 7개를 어떻게 이미지로 만드나
- 차트: 서비스마다 차트인가, 하나인가. Postgres·Redis 는 어떻게 두나
- Kafka·Debezium: Strimzi 로 무엇을 만드나, 버전은
- 검증: 어디서 무엇을 확인하나

## 결정

### 이미지: 공용 Dockerfile 하나, 빌드는 이미지 밖에서

- `deploy/docker/service.Dockerfile` 이 Gradle 이 만든 bootJar 를 받아 Spring Boot 레이어(의존성·로더·애플리케이션)로 풀어 실행한다. 비 root, `MaxRAMPercentage=75`
- 이미지 안에서 Gradle 을 돌리지 않는다. 서비스 7개마다 의존성을 다시 받게 되고, CI 는 이미 bootJar 를 만든다
- Paketo(`bootBuildImage`)·Jib 는 쓰지 않는다. 새 도구 없이 Dockerfile 하나로 7개가 같고, compose 의 `java -jar` 와 같은 JAR 를 쓴다

### 차트: `deploy/helm/commerce-saga` 하나

- 서비스 7개 + 화면 + Postgres·Redis·Kafka 가 한 릴리스다. 서비스마다 차트를 두면 값(포트·DB·Kafka 주소)이 일곱 군데로 흩어진다. 서비스는 `values.services` 의 한 항목(포트, DB, outbox 여부, 추가 env)이고 템플릿 하나가 Deployment·Service·DB Secret 을 만든다
- 설정은 **각 서비스 application.yml 의 환경변수를 채우기만** 한다. 서비스 코드·설정은 그대로다
- 서비스 경계: 서비스마다 자기 DB 계정 Secret 만 받는다(다른 서비스 DB 비밀번호를 갖지 않음). 비밀번호는 모두 로컬 개발용 값
- **Postgres·Redis 는 오퍼레이터 없이** 차트 안의 StatefulSet·Deployment 로 둔다(compose 와 같은 단일 인스턴스). 새 오퍼레이터는 Strimzi 하나로 끝낸다. 운영이면 관리형 DB·오퍼레이터(CloudNativePG 등)로 바꿀 자리다
- Postgres 초기화 SQL 은 `infra/postgres/init` 의 사본을 차트에 둔다(Helm 은 차트 밖 파일을 못 읽는다). CI 가 두 파일이 같은지 검사한다
- 서비스 trace·로그는 차트 안 alloy 로 보낸다(아래 "관측성"). 관측성을 끄면 내보내지 않는다(`TRACING_SAMPLING_PROBABILITY=0`, `OTLP_LOGGING_EXPORT_ENABLED=false`)
- auth-service 는 서명 키를 주지 않으면 임시 키라(ADR 0008) replicas 1 에 `Recreate` 전략으로 시작했다. RollingUpdate 면 재배포 중 키가 다른 옛·새 Pod 가 함께 응답해, 방금 받은 토큰이 다른 Pod 의 JWKS 로 검증돼 401 이 될 수 있다 → 아래 "auth-service 서명 키" 에서 Secret 으로 고정하고 RollingUpdate 로 바꿨다

### Kafka: Strimzi `Kafka` + `KafkaNodePool`(KRaft) + `KafkaTopic`, 버전 4.3.2

- 노드 하나가 broker·controller 를 겸한다(kind·CI). 토픽은 compose 처럼 `KafkaTopic` 으로 명시적으로 만들고 브로커 자동 생성을 끈다(DLT 포함 16개 + heartbeat 5개)
- **Kafka 4.3.2**: 최신 Strimzi 1.3.1(2026-11-04)이 지원하는 마지막 버전이다. 서비스의 클라이언트는 4.4.0(compose 브로커와 같음)이고 4.3 브로커와 호환된다. Strimzi 가 4.4 를 지원하면 맞춘다

### relay: Strimzi `KafkaConnect` + 서비스별 `KafkaConnector` (ADR 0004 의 배포 기준)

- Connect 이미지(`deploy/docker/connect.Dockerfile`)는 Strimzi Kafka 이미지에 Debezium Postgres 플러그인(compose 와 같은 버전·SHA-512)을 얹는다. Strimzi 의 `build`(클러스터에서 빌드해 레지스트리에 올림)는 kind 에 레지스트리가 없어 쓰지 않는다
- 커넥터 설정은 compose 의 `infra/connect/<서비스>-outbox.json` 과 같다(slot·publication 이름, Outbox Event Router, heartbeat). 커넥터를 REST 가 아니라 CR 로 관리한다(`strimzi.io/use-connector-resources`)
- DB 비밀번호는 Connect 컨테이너가 서비스 DB Secret 을 env 로 받고, 커넥터는 `${env:...}`(EnvVarConfigProvider)로 읽는다. CR 에 비밀번호를 쓰지 않는다
- 서비스는 `OUTBOX_RELAY_ENABLED=false`. `debezium.enabled=false` 면 스케줄러 relay 로 돈다

### 검증: PR 마다 CI 의 kind

- `.github/workflows/k8s.yml`: kind → 이미지 빌드·`kind load` → Strimzi(Helm OCI) → 차트 → Kafka·토픽·Deployment·커넥터 Ready 까지 기다림 → `kubectl port-forward` 로 compose 때와 같은 로컬 포트에 연결 → 기존 스모크(시나리오 0·1·9·10)를 그대로 → Debezium 이 발행했는지(커넥터 5개 Ready, outbox 비어 있음, 활성 slot 5개)
- 스크립트(`scripts/k8s-deploy.sh`, `k8s-port-forward.sh`)는 로컬 kind 에서도 같다
- 장애 시나리오(서비스 다운, 커넥터 중단 등)는 compose 기준 e2e 워크플로가 계속 증명한다. k8s 워크플로는 "같은 시스템이 k8s 에서도 같은 결과"까지

## 결과

- 좋아진 것: 서비스 코드 변경 없이 같은 JAR·같은 커넥터 설정으로 k8s 에 올라간다. PR 마다 kind 에서 Saga·보상·소유권·멱등 주문과 Debezium 발행까지 확인된다
- 감수한 것: Postgres·Redis 는 단일 인스턴스(운영 수준 아님). Kafka 브로커 버전이 compose(4.4.0)와 다르다(4.3.2). 커넥터 설정이 compose json 과 차트 두 곳에 있다(바꿀 때 같이 바꾼다). 클러스터 안 trace 없음

## K-2 추가 결정: slot 준비 전 outbox 쓰기를 막는다 (ADR 0004 위험 4 해결)

- 문제: Debezium 모드의 `OutboxWriter` 는 행을 넣고 바로 지운다. replication slot·publication 이 생기기 전에 커밋한 메시지는 WAL 에서 읽을 곳도, 테이블에도 없어 **영영 발행되지 않는다**. compose 는 배포 순서(서비스 → 커넥터 → 트래픽)로 피했지만, k8s 에서는 Pod 가 뜨자마자 Kafka 를 소비하고(진행 중인 Saga 의 응답·커맨드), 스케줄 작업(타임아웃 재전송·결제 보정)도 돈다. 스케줄러 relay 로 돌던 배포를 Debezium 으로 바꾸는 업그레이드에서 그대로 생긴다(Codex P0 지적)
- 결정: `OutboxWriter` 가 Debezium 모드에서 쓰기 전에 **이 DB 에 logical slot 이 있고 outbox 가 publication 에 들어 있는지** 확인한다(`DebeziumRelayReadiness`). 없으면 `OutboxNotReadyException` 으로 트랜잭션을 롤백한다
  - Kafka 리스너: 처리 기록(`processed_message`)까지 함께 롤백되고, 에러 핸들러가 일시 오류로 보고 재시도한다(DLT 로 보내지 않음). 커넥터가 slot 을 만들면 이어서 처리
  - 스케줄 작업: 다음 주기에 다시. HTTP 쓰기(주문·가입): 실패 응답, 다시 보내면 된다(주문은 Idempotency-Key)
  - 준비된 뒤에는 5초 동안 결과를 재사용하고, 준비 전에는 매번 조회한다. slot 을 지우면 5초 안에 다시 막힌다
- 기본값: Debezium 모드 `OutboxWriter` 는 이 확인을 기본으로 한다(빠뜨려도 안전한 쪽). 스케줄러 모드는 행이 남으므로 확인하지 않는다
- 감수한 것: slot 이 생길 때까지 그 서비스의 쓰기가 멈춘다(유실 대신 지연). 커넥터가 계속 안 뜨면 `DebeziumSlotCheck` 경고와 Kafka lag 경보(`ConsumerLagHigh`)로 보인다

## K-3 추가 결정 (ArgoCD, edge)

- **ArgoCD app-of-apps**: `deploy/argocd/root.yaml` 하나만 apply 한다. 자식 Application(Strimzi, Envoy Gateway, commerce-saga)은 `deploy/argocd/apps` 의 작은 Helm 차트라 `revision` 값 하나로 모두 같은 커밋을 본다. 플랫폼이 먼저(sync-wave -2), CRD 가 아직 없을 때는 dry-run 을 건너뛰고 재시도한다. CI 는 PR 커밋으로 sync 해 Synced·Healthy 를 확인한다
- **edge 는 Gateway API(`Gateway`·`HTTPRoute`) + Envoy Gateway**. ingress-nginx 가 2026년에 은퇴해 Ingress 대신 표준의 다음 API 를 쓴다. **화면(Next)만 밖으로 연다**. 브라우저는 Next 만 보고 Next 서버만 Spring Gateway 를 부르므로(ADR 0011) Spring Gateway·서비스·DB·Kafka·Redis 는 내부망에 둔다(AGENTS "외부 공개는 edge 만")
- Envoy 의 Service 타입은 값으로 둔다. kind 는 LoadBalancer 가 없어 ClusterIP(LoadBalancer 면 주소를 못 받아 Gateway 가 Programmed 가 되지 않는다)
- 감수한 것: 이미지는 레지스트리 없이 `kind load` 라 ArgoCD 만으로 끝나지 않는다(CI·로컬 스크립트가 먼저 넣는다). ArgoCD 는 공개 GitHub 저장소를 읽는다

## K-4 추가 결정 (EKS: GHCR + ArgoCD GitOps)

- **CD 는 pull 방식**: CI(`release` 워크플로)는 이미지를 GHCR 에 올리고 배포 브랜치 `release/eks` 를 옮기기만 한다. 클러스터 안의 ArgoCD 가 그 브랜치를 보고 sync 한다. CI 에 클러스터 자격증명을 두지 않는다
- **레지스트리는 GHCR(public)**: `GITHUB_TOKEN` 으로 push, AWS 쪽 설정(ECR·IAM OIDC) 없음, 노드는 인증 없이 pull
- **개발용 시드 사용자를 넣지 않는다**: 인터넷에 열리므로 EKS 값에서 `AUTH_FLYWAY_LOCATIONS` 를 `classpath:db/migration` 만으로 둔다(저장소에 공개된 admin 비밀번호로 결제 장애 주입이 가능해지는 것을 막음). 가입자 id 를 1000 부터 시작하는 구문은 시드에만 있었으므로 auth-service `V3__user_id_starts_at_1000` 으로 옮겨, 시드 없이도 가입자가 point-service 의 시연용 계정(1~4)을 물려받지 않게 한다 (ADR 0018 이후 V3 는 지웠다: 가입 id 가 UUIDv7 이라 시드 id 와 겹치지 않는다) (2026-12-30: 앱과 차트의 기본값도 시드 없음으로 바꾸고 kind 만 `values-kind.yaml` 로 켠다. EKS 값은 그대로 둔다)
- **이미지 태그 = 커밋 해시 = ArgoCD 가 sync 하는 revision**: EKS root(`deploy/argocd/eks/root.yaml`)가 `$ARGOCD_APP_REVISION` 을 자식의 `revision`·`imageTag` 로 넘긴다. main 은 ruleset 으로 PR 만 받아 태그를 Git 에 커밋하는 봇이 어렵고, ArgoCD Image Updater 는 root 의 selfHeal 과 부딪친다. 브랜치를 이미지 push 뒤에만 옮기므로 이미지 없는 커밋이 배포되지 않는다
- 감수한 것: 서비스 하나만 바뀌어도 9개를 다시 빌드하고 모두 새 태그로 롤링한다(태그 = 커밋. → 아래 "바뀐 서비스만 배포"에서 이미지별 태그로 바꿈). http(TLS 전)라 Secure 쿠키를 임시로 끈다. 이미지는 amd64 만(→ 아래 "멀티 아키텍처"에서 arm64 추가)

## 바뀐 서비스만 배포 (2026-11-25, K-4 다음)

K-4 는 태그 = ArgoCD 가 sync 하는 커밋 해시 하나라, 서비스 하나만 바뀌어도 이미지 11개를 다시 빌드하고 앱 Pod 10개를 모두 롤링했다. 컨슈머 전부가 재시작해 Kafka 리밸런스가 연달아 일어나고, 바꾸지 않은 서비스까지 재시작해 장애 범위가 넓어진다.

- 결정: **이미지별 태그를 배포 브랜치에 커밋한다.** release 워크플로가 마지막 배포 이후 바뀐 이미지만 빌드하고(태그 = 이번 main 커밋 해시, 나머지는 이전 태그), `release/eks` 에 release 커밋(그 main 커밋의 파일 + `deploy/argocd/apps/release-tags.yaml`)을 얹는다. apps 차트(`templates/commerce-saga.yaml`)가 이 파일을 `.Files` 로 직접 읽어 앱 차트에 넘기고, 차트가 `image.tags.<이름>` 을 공통 `image.tag` 보다 먼저 쓴다. 태그가 그대로인 Deployment 는 ArgoCD 비교에서 차이가 없어 롤링되지 않는다. root 의 valueFiles 로 읽지 않은 이유: root 는 Git 에서 다시 읽히지 않아(처음 한 번 apply) 이미 등록된 클러스터는 root 를 다시 apply 해야 하고, 그 전에 새 형식 release 가 나가면 모든 이미지가 release 커밋 해시(이미지 없음)를 받는다
- **비교 기준은 마지막 배포 커밋**(`release-tags.yaml` 의 `releasedCommit`)이다. 직전 커밋과 비교하면 release 의 `concurrency` 로 중간 실행이 건너뛰어지거나 실행이 실패했을 때 그 변경을 놓친다. 마지막 배포 커밋은 성공했을 때만 바뀌므로 다음 실행이 빠진 것을 모두 잡는다
- **바뀐 것 판단은 경로로**(`scripts/release-plan.sh`): 서비스 폴더 → 그 서비스, 공유 모듈·빌드 설정·서비스 Dockerfile → 백엔드 전부, `frontend/` → frontend, Connect Dockerfile → connect. 서비스끼리 코드 의존이 없다는 규칙(AGENTS.md)이 있어 이 매핑이 성립한다
- **release 커밋의 부모는 (이전 release 커밋, main 커밋)**: `release/eks` 가 force push 없이 앞으로만 가고 `git log --first-parent` 가 배포 이력이 된다. 롤백은 옛 release 커밋으로 브랜치를 되돌린다
- 고르지 않은 것
  - 내용 해시 태그(이미지 입력 파일의 tree 해시): 상태 없이 멱등이지만 태그로 어느 커밋인지 알기 어렵다. 우리는 마지막 배포 커밋이 이미 `release/eks` 에 있어 커밋 해시 태그 + 경로 비교로 같은 결과를 낸다
  - ArgoCD Image Updater: 컴포넌트가 하나 늘고, root 의 selfHeal·app-of-apps 와 값 덮어쓰기가 얽힌다
  - 서비스마다 Application(ApplicationSet): 서비스별 sync·롤백이 되지만 차트·values 를 서비스별로 나눠야 한다. 지금은 한 차트로 충분하다
- 감수한 것: `release/eks` 의 최신 커밋이 main 커밋이 아니라 봇 커밋이다(어느 main 커밋인지는 메시지 `release: <커밋>` 과 `releasedCommit`). 로컬·CI 의 kind 검증은 `image.tags` 없이 공통 태그로 돌아 이미지별 태그 경로는 렌더링(`helm template`)으로만 확인한다

## 배포 전 main CI 대기 (2026-11-25, 바뀐 서비스만 배포 다음)

release 는 main CI 와 동시에 돌고 main CI 는 다음 머지에 취소됐다(concurrency). 배포 전 검증이 PR CI 하나뿐이라, squash 머지로 PR 이 main 최신이 아니었던 경우 합친 결과가 검증 없이 배포될 수 있었다.

- 결정: **release 첫 잡(`ci`)이 main CI 통과를 기다린다**(`scripts/release-ci-gate.sh`). 실패·취소가 있으면 이미지를 만들지 않고 멈춘다
- **판정 범위는 마지막 배포 이후의 main 커밋 전부이고, 커밋마다 모든 실행이 통과해야 한다.** CI 가 경로 필터로 돌고 backend 는 바뀐 모듈만 빌드해서, 이번 커밋만 보거나 뒤 커밋의 같은 워크플로 통과로 앞 실패를 대신하면 앞 커밋에서 깨진 모듈이 검증 없이 배포된다(바뀐 서비스만 배포와 같은 이유로 "마지막 배포 커밋" 기준). 뒤 커밋이 고쳤다면 사람이 확인하고 수동 실행 입력 `ci_from`(그 커밋부터만 판정)으로 넘긴다
- 실행이 아직 API 에 안 보이는 것과 경로 필터로 안 도는 것을 구분하려고, 문서만 바꾼 게 아닌 커밋은 codeql 실행(그런 push 마다 항상 돈다)이 보일 때까지 기다린다. 한 push 의 워크플로 실행은 함께 만들어진다
- **main 의 CI 는 취소하지 않는다**: concurrency 그룹을 PR 은 브랜치, 그 밖은 실행 id 로 나눈다. 그룹이 같으면 `cancel-in-progress: false` 여도 대기 중인 실행이 다음 실행에 밀려 취소된다
- 고르지 않은 것
  - 필수 status check + "브랜치 최신 상태 요구": 머지 전에 막을 수 있지만 경로 필터를 job 안 판단으로 바꿔야 하고 PR 마다 rebase 가 필요하다. 지금은 배포만 막는다
  - `workflow_run` 으로 release 를 CI 완료 뒤에 시작: CI 워크플로가 여럿이고 경로로 일부만 돌아 "다 끝났다"를 알려면 결국 같은 조회가 필요하다
- 감수한 것: 배포가 main CI 시간(10~15분)만큼 늦어지고, 대기하는 동안 러너 하나를 쓴다. main CI 가 깨지면 다른 서비스 배포도 멈추고, 고친 뒤에는 `ci_from` 으로 수동 실행해야 한다(자동으로 넘기지 않는다). 일시 실패는 CI 와 release 를 다시 돌려야 한다
- 보완 (2026-12-09, PR #212): 커밋마다 보는 판정은 **backend 만** 남긴다. 2026-12-07 compose 의 일시 실패 하나가 범위에 남아, 뒤 커밋에서 compose 가 통과해도 이틀 동안 모든 배포가 멈췄다. backend 말고는 돌 때마다 전체를 검증하므로(경로 필터는 돌지 말지만 정한다) 워크플로마다 범위 안 **가장 최근 커밋의 실행**으로 판정한다: 뒤 커밋에서 통과하면 앞 커밋의 실패는 지나가고(로그에 notice), 이번 커밋에서 안 돌았으면 마지막으로 돈 커밋의 결과다. backend(바뀐 모듈만 빌드)는 위 이유 그대로 커밋마다(`PER_COMMIT`)
- 보완 (2026-12-30): main CI 의 무거운 잡(e2e·browser-e2e·compose·infra·k8s)은 **PR 이 똑같은 내용으로 이미 통과했으면 건너뛴다**(`scripts/pr-results.sh`). main 을 다시 도는 까닭은 PR 이 main 최신이 아니었을 때 합친 결과를 보려는 것인데, PR 이 검사한 merge 커밋과 main 커밋의 부모·tree 가 같으면 그 결과를 이미 본 것이다. 하나라도 확인하지 못하면 전부 돈다. 감수한 것: 같은 내용을 두 번 돌려 드러나던 가끔 실패하는 테스트를 덜 보게 된다(k8s 는 매일 실행이 남는다). 조건은 [ci-cd.md](../ci-cd.md) "main 에서 다시 돌지 않는 경우"

## 관측성 추가 결정 (2026-11-24, ADR 0013 로그·수집기 다음)

- 차트 `templates/observability.yaml` 에 compose 와 같은 구성을 둔다: alloy(수집기: trace·로그 → tempo·loki, 메트릭을 긁어 → prometheus), prometheus(저장·경보 규칙), grafana(데이터 소스·대시보드). `observability.enabled` 기본 true. 메트릭 수집을 Alloy 로 옮긴 것은 2026-11-25 (ADR 0013 "메트릭도 Alloy 로")
- **Service 이름을 compose 컨테이너 이름과 같게** 해서 설정 파일을 그대로 쓴다. Helm 은 차트 밖 파일을 못 읽어 `files/observability` 에 사본을 두고 CI 가 `diff` 로 같은지 본다(초기화 SQL 과 같은 방식). 서비스 주소만 달라서 alloy 환경 변수 `METRICS_SERVICE_TARGETS` 를 `values.services` 로 만들어 넣는다(job·라벨은 같아 경보 규칙을 그대로 쓴다). k8s 에만 있는 수집(노드 kubelet 의 컨테이너 메모리, `kubernetes.alloy`)은 차트 템플릿에 두고, 이를 위해 alloy 에 ServiceAccount·ClusterRole(노드 읽기)을 준다
- 공식 Helm 차트(grafana/loki, kube-prometheus-stack 등)를 쓰지 않았다: 단일 바이너리 하나씩이면 되는 로컬·CI 규모에 비해 무겁고(오퍼레이터·CRD·여러 컴포넌트), compose 와 설정이 갈라진다. 운영이면 이 차트들과 오브젝트 스토리지로 바꾼다
- kafka-exporter 는 compose 와 같은 이미지를 Deployment 로 둔다. Strimzi 의 `kafkaExporter` 는 Service 를 만들지 않아 정적 대상으로 긁을 수 없다(Pod 디스커버리는 RBAC 가 더 든다)
- 저장은 emptyDir(Pod 가 바뀌면 사라짐). 밖으로는 열지 않는다(edge 는 화면만). `scripts/k8s-port-forward.sh` 가 Grafana 3030·Tempo 3210·Loki 3110·Prometheus 9091 을 compose 와 같은 포트로 연결한다
- CI `kind` 잡이 시나리오 11(11a·11b·11c: trace 하나에 다섯 서비스, 주문 id 검색, 같은 trace_id 로그가 Loki 에)과 메트릭 수집(alloy 가 보낸 서비스 7 + kafka-exporter up, 경보 규칙 적재)을 확인한다

## 멀티 아키텍처 이미지 (2026-11-24, K-4 다음)

- 이미지 11개(서비스 9 + 화면 + Connect)를 linux/amd64 + linux/arm64 로 낸다. EKS 노드가 Graviton(arm64, 같은 성능에 더 싸다)이어도, 개발자가 Apple Silicon 에서 받아도 같은 `<이름>:<커밋>` 을 쓴다
- **아키텍처별 네이티브 러너**(`ubuntu-latest`, `ubuntu-24.04-arm`)에서 각각 `<커밋>-amd64`·`<커밋>-arm64` 로 빌드·push 하고, `manifest` 잡이 `docker buildx imagetools create` 로 `<커밋>` 하나에 묶는다. 두 아키텍처가 다 들어갔는지 확인한 뒤에만 `release/eks` 를 옮긴다
- QEMU 에뮬레이션(buildx `--platform` 하나로)은 설정이 짧지만 arm64 쪽 `npm ci`·`next build` 가 몇 배 느리다. 네이티브 러너는 공개 저장소면 무료
- Dockerfile 은 그대로다. jar 는 아키텍처와 무관하고, 베이스(`eclipse-temurin:25-jre`, `node:26-alpine`, Strimzi Kafka)와 EKS 가 받는 공개 이미지(Postgres·Redis·Strimzi·관측성·Envoy Gateway)가 모두 arm64 를 제공한다(2026-11-24 `imagetools inspect` 로 확인)
- 감수한 것: 아키텍처별 태그(`-amd64`, `-arm64`)가 GHCR 에 같이 남는다. bootJar 를 러너마다 한 번씩 빌드한다. CI 의 kind 검증은 amd64 러너에서만 돈다(arm64 이미지는 빌드까지만 확인)

## auth-service 서명 키 (2026-11-25)

임시 키 + `Recreate` 는 배포 때마다 auth-service 가 약 1분 비어(`ServiceDown` 경보) 이전 access token 이 모두 무효였다. 키를 Secret 하나로 고정한다.

- **앱은 읽기만 한다.** Secret(`authJwtKey.secretName`, 기본 `auth-jwt-key`)의 `private.pem`(RSA 2048, PKCS#8 PEM)을 `/etc/auth-jwt` 에 읽기 전용으로 마운트하고 `AUTH_JWT_PRIVATE_KEY_LOCATION=file:/etc/auth-jwt/private.pem`, `kid` 는 `AUTH_JWT_KEY_ID` 로 받는다. 키를 만드는 일은 앱 밖이다
- **로컬 k8s(kind·docker-desktop + Argo CD)는 hook Job 이 한 번 만든다**(`templates/auth-jwt-key.yaml`). Helm hook `pre-install,pre-upgrade` 이고 Argo CD 는 이를 PreSync 로 돌린다(Argo CD 문서 "Helm Hooks"). Secret 이 있으면 건드리지 않고, 없을 때만 만든다(동시 실행으로 AlreadyExists 면 성공). 권한은 그 namespace 의 secrets get·create 뿐
- **Secret 은 차트 매니페스트에 넣지 않는다.** 차트에 두면 Argo CD 가 sync 마다 덮어쓰거나 prune 해 키가 바뀐다. Job 이 만든 Secret 에는 Argo CD 추적 표시가 없어 Argo CD 가 관리하지 않는다(일부러). Helm `lookup` + `randAlphaNum` 같은 방식은 Argo CD 가 `helm template` 으로 렌더해 lookup 이 늘 비므로 쓸 수 없다
- **EKS 등은 외부 비밀 저장소가 같은 이름의 Secret 을 채운다**(External Secrets 등). 그때는 Job 을 끈다. 앱 쪽 설정은 같다. 실제로는 [ADR 0065](0065-eks-external-secrets.md) 로 했다
- **Secret 을 지우면** 다음 sync 의 Job 이 새 키를 만들고, auth-service 가 다시 뜰 때(재배포·재시작) 새 키로 서명한다. 그 전 access token 은 검증되지 않아 401 → 화면은 refresh 로 새 토큰을 받는다. 키를 바꾸면서 옛 토큰을 살리려면 ADR 0008 의 `auth.jwt.retired-keys` 를 쓴다
- auth-service 를 `RollingUpdate`(`maxUnavailable: 0`, `maxSurge: 1`)로 바꿨다. 옛·새 Pod 가 같은 키라 함께 응답해도 된다. replicas 도 늘릴 수 있다
- Job 이미지: `alpine/openssl:3.5.8`(키 생성, initContainer) + `alpine/kubectl:1.36.1`(Secret 생성). 둘 다 sh 가 있는 alpine 기반, amd64·arm64. bitnami 이미지는 2025년 배포 정책 변경으로 쓰지 않는다. 비 root(65534)·읽기 전용 루트·capability 없음, 키는 메모리 emptyDir 에만 둔다
- 감수한 것: PreSync hook 이라 sync 마다 Job 이 한 번 돈다(수 초). Job 이 실패하면(이미지 pull 실패 등) 그 sync 전체가 실패한다. 키 자동 교체는 없다

