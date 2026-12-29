# CI/CD 워크플로

`.github/workflows/` 의 워크플로가 언제 무엇을 하는지 정리한다. 워크플로를 바꾸면 이 문서도 같이 고친다.

## 한눈에

| 이벤트 | 도는 것 |
|---|---|
| 기능 브랜치 push (PR 없음) | 없음. `push` 트리거는 전부 `main` 한정 |
| PR 열기 / PR 에 push | `ci` 하나가 돌아 바뀐 경로에 맞는 CI(아래 표)를 부르고 `ci-passed` 로 판정. PR 에 추가 push 하면 Codex 재리뷰 요청 |
| main 머지 (= main push) | 같은 CI 를 main 에서 한 번 더(PR 이 똑같은 내용으로 통과한 무거운 잡은 제외, 아래 "main 에서 다시 돌지 않는 경우") + `release`(이미지 → `release/eks` → EKS ArgoCD) |
| 정기 | `k8s` 매일 04:00 KST, CodeQL 매주 월 03:00 KST, Dependabot 매주 |
| 워크플로가 끝날 때·PR 열림·머지 | `notify` 가 Discord 로 알림 (아래 "알림") |

PR 은 `ci` 의 `concurrency` 로 연달아 push 하면 앞 실행(부른 워크플로 포함)을 취소하고 마지막 것만 돈다. **main 의 CI 는 취소하지 않는다**: `release` 가 커밋마다 그 커밋의 main CI 결과를 기다리기 때문이다. `release` 는 취소하지 않고 한 번에 하나씩 돈다.

## PR 진입점 (`ci`)

PR 에서는 아래 CI 워크플로가 각자 돌지 않고 `ci.yml` 하나가 돈다(경로 필터 없음, 모든 PR).

1. `changes`: PR 의 바뀐 파일로 어느 CI 를 돌릴지 정한다. 정규식은 아래 표의 경로(각 워크플로의 `push: main` 경로)와 같게 유지한다. `ci.yml` 자신이 바뀌면 전부
2. 고른 워크플로를 `workflow_call` 로 부른다. 체크 이름은 `backend / backend`, `e2e / saga (scheduler)` 처럼 앞에 워크플로 이름이 붙는다
3. `ci-passed`: 부른 잡이 모두 성공(또는 건너뜀)이면 통과. **ruleset 필수 체크는 이것 하나**다. docs·md 만 바뀐 PR 은 아무것도 부르지 않아 몇 초 만에 통과한다

main push·schedule·수동 실행은 각 워크플로가 자기 트리거로 돈다. 그래서 경로가 두 군데(워크플로의 `push.paths`, `ci.yml` 의 정규식)에 있다. 하나를 바꾸면 다른 쪽도 같이 고친다.

### main 에서 다시 돌지 않는 경우

`e2e`·`browser-e2e`·`compose`·`infra`·`k8s` 는 main push 에서 먼저 `pr-results`(`scripts/pr-results.sh`)를 부른다. **머지된 PR 의 CI 가 checkout 한 merge 커밋이 이번 main 커밋과 부모(직전 main)도 tree 도 같으면** 그 실행에서 성공한 잡은 건너뛴다. 같은 파일을 같은 잡으로 두 번 검사하는 셈이기 때문이다. 워크플로 실행 자체는 남아 성공으로 끝나므로 `release` 의 판정은 그대로다.

- 전부 도는 경우: PR 이 검사한 뒤 main 이 바뀜, PR CI 실패·미완료, PR 에서 건너뛴 잡(예: 서비스 코드만 바뀐 PR 의 argocd), 포크 PR, 직접 push, 의존성 정의가 바뀜(main 에서 돌아야 캐시가 새로 저장된다), API 조회 실패 등 하나라도 확인하지 못한 경우
- `argocd` 는 PR head 를 checkout 하므로 head 의 tree 도 같아야 한다
- 매일·수동 실행과 Re-run all jobs 는 늘 전부 돈다. main 에서 다시 확인하고 싶으면 그 실행을 Re-run all jobs 한다
- 짧은 `backend`·`frontend`·`codeql`·`terraform`·`ec2-screens` 는 그대로 main 에서도 돈다
- 잡을 이름(`k8s / kind`)으로 찾는다. 잡 이름을 바꾸면 그 워크플로의 `if` 도 같이 바꾼다. 안 바꾸면 건너뛰지 못하고 전부 돌 뿐이다

## 워크플로별

| 워크플로 | 체크 이름 | 도는 조건 (main push 경로 = PR 에서 `ci` 가 부르는 조건) | 하는 일 |
|---|---|---|---|
| `backend` | backend | `services/` `libs/` `tools/` `build-logic/` `gradle/` `*.gradle.kts` `gradle.properties` `gradlew` | 바뀐 서비스·도구만 빌드·테스트(Testcontainers 포함)·버그 검사(Error Prone, 컴파일 때 오류 등급만)·포맷 검사(Spotless, main 과 달라진 Java 파일만). `libs/`·`build-logic/`·Gradle 설정이 바뀌면 전체 |
| `e2e` | saga (scheduler), saga (debezium) | `services/` `libs/` `tools/` `build-logic/` `infra/` `scripts/` | compose + 서비스 10개를 띄우고 시나리오 스모크. relay 두 모드(libs/outbox 스케줄러, Debezium) matrix |
| `browser-e2e` | playwright | `frontend/` `services/` `libs/` `build-logic/` `infra/` | 인프라 + 서비스 + Next(production)를 띄우고 Playwright 화면 시나리오 |
| `frontend` | frontend | `frontend/` | format·lint·typecheck·Vitest·`next build`·Docker 이미지 빌드 확인 |
| `pr-results` | check | main push 에서 `e2e`·`browser-e2e`·`compose`·`infra`·`k8s` 가 부름 | PR 이 똑같은 내용으로 이미 통과한 잡 목록 (위 "main 에서 다시 돌지 않는 경우") |
| `infra` | compose-up, obs-s3 | `infra/` `scripts/smoke-obs-s3.sh` `deploy/ec2/docker-compose.ec2-obs-s3.yml` | compose 가 뜨는지, 토픽·Connect 플러그인·replication 권한·서비스 DB 분리(8개)·Redis 확인(compose-up). Loki·Tempo 의 S3 저장을 RustFS 로: 정상 종료 때 `loki/`·`tempo/` 로 올라가고 WAL 볼륨을 지워도 S3 에서 다시 찾는지, EC2 조합에서 로컬 키가 빠지는지(obs-s3, ADR 0040) |
| `terraform` | test, eks-scripts, eks-shellcheck | `deploy/ec2/terraform/` `deploy/eks/` `scripts/eks.ps1`·`eks-up.sh`·`eks-down.sh` | Terraform 네 곳(EC2, EKS base·infra·cdn)의 형식(`fmt -check`)·`validate`·`terraform test`(mock 공급자, AWS 계정 없음, ADR 0039·0068). EKS 켜기·끄기 스크립트는 Windows 에서 가짜 명령으로 순서와 멈추는 조건을 본다 |
| `ec2-screens` | test | `deploy/ec2/upload-screens.sh`·`check-cdn.sh`·`tests/`·`terraform/spa-index.js` | EC2 화면 S3 업로드: shellcheck, SPA 함수(`node --test`), release/eks 의 화면 이미지를 RustFS(S3 호환)에 실제로 올려 Cache-Control·Content-Type·50x.html 제외·옛 자산 남김 확인(ADR 0039) |
| `k8s` | kind, argocd, eks-secrets | `deploy/` `services/` `libs/` `build-logic/` `frontend/` `infra/postgres/` 관측성 설정(`infra/alloy·tempo·loki·obs-s3·prometheus·grafana·alertmanager/`) `scripts/k8s-*.sh` `scripts/eks-*` `scripts/smoke-tracing.sh` (+ 매일 schedule, 수동) | 차트의 infra 사본 diff, kind 에 Helm 차트(Strimzi 포함)로 올리고 스모크·Debezium·관측성 확인(kind). 같은 구성을 ArgoCD 로 sync(argocd). **argocd 는 PR 에서 `deploy/`·`scripts/k8s-*`·이 워크플로가 바뀔 때만** 돌고(서비스 코드만 바뀐 PR 은 kind 가 같은 차트로 확인), main push(PR 에서 같은 내용으로 통과했으면 제외)·매일·수동 실행에서는 돈다. kind 는 PR 을 main 과 합친 merge 커밋으로, argocd 는 PR head 커밋으로 이미지를 빌드한다(ArgoCD 가 차트를 GitHub 의 head 커밋에서 가져오므로 이미지와 차트를 같은 커밋으로 맞춤) |
| `codeql` | analyze (java-kotlin), analyze (javascript-typescript), analyze (actions) | `docs/**`·`*.md` 만 바뀐 경우 제외 전부 (+ 주간 schedule) | 정적 분석(security-and-quality). javascript-typescript 는 `frontend/` |
| `Codex review on push` | request-review | 열린 PR 에 push(`synchronize`). draft·fork·Dependabot push 제외 | `@codex review` 댓글로 재리뷰 요청. PR 을 열 때·ready 로 바꿀 때는 Codex 가 스스로 리뷰 |
| `release` | ci, plan, images (amd64), images (arm64), manifest | main push, `docs/**`·`*.md` 만 바뀐 경우 제외 (+ 수동 실행) | 아래 "배포" |
| `release-retry` | retry | main push 로 돈 CI(`release` 가 기다리는 워크플로)를 다시 돌려 성공했을 때(`workflow_run`) | 마지막 release 가 실패했고 main 최신이 아직 배포되지 않았으면 release 를 다시 돌린다. 아래 "배포" |
| `notify` | pr-event, workflow-result, pr-passed | 위 워크플로가 끝날 때(`workflow_run`), PR 열림·ready·머지·닫힘 | 아래 "알림" |

**Gradle 의존성과 Maven Central 429**: 잡마다 `setup-gradle` 이 의존성을 캐시한다. 그래도 새 의존성은 main 에서 여러 잡이 한꺼번에 처음 받는다(PR 이 저장한 캐시는 main 이 읽지 못한다). 저장소가 429 를 주면 약 1분까지 다시 받게 하고(`gradle.properties`, `scripts/check-gradle-retry.sh` 가 확인), 바뀐 서비스만 빌드하는 `backend`·`release` 는 이번에 안 쓴 의존성을 캐시에서 지우지 않는다(`cache-cleanup`, 전체를 빌드할 때만 지움).

각 워크플로 파일 자기 자신이 바뀌어도 그 워크플로가 돈다. docs 만 바꾼 PR 은 `ci` 의 `changes`·`ci-passed` 만 돌고 Codex 리뷰를 받는다.

## 머지

- `main` 은 ruleset 으로 보호한다: 직접 push·삭제·force push 금지, PR 로만 머지(squash)
- **필수 status check 는 `ci-passed` 하나**(출처 GitHub Actions, "브랜치 최신 상태 요구"는 끔). CI 가 통과하기 전에는 머지 버튼이 막힌다. 판정은 알림(`notify`)과 떨어져 있어 Discord 가 실패해도 머지에 영향이 없다
- 머지 조건 중 **마지막 커밋에 Codex 지적 없음은 체크가 아니라 사람이 확인한다** ([PROGRESS 0절](PROGRESS.md))
- `ci-passed` 이름을 바꾸면 ruleset 도 같이 바꾼다. 다른 워크플로에 같은 이름의 잡을 두지 않는다(필수 체크는 이름으로 매칭되고, 건너뛴 잡도 통과로 친다)
- **배포는 main CI 가 통과한 커밋만 한다.** squash 머지라 PR 이 main 최신이 아니었으면 합친 결과는 머지 뒤 main CI 에서야 처음 돈다. 그래서 `release` 의 첫 잡(`ci`, `scripts/release-ci-gate.sh`)이 **마지막 배포 이후의 main 커밋들**의 CI(위 표의 CI 워크플로)가 끝나길 기다리고, 통과해야 다음으로 간다. 실패·취소면 이미지도 만들지 않고 멈춘다. 워크플로마다 범위 안 **가장 최근 커밋의 실행**(다시 돌렸으면 마지막 실행)으로 판정한다: 뒤 커밋에서 통과하면 앞 커밋의 일시 실패는 지나가고, 이번 커밋에서 경로 필터로 안 돌았으면 마지막으로 돈 커밋의 결과다. backend 만 **커밋 하나하나**가 통과해야 한다: 바뀐 모듈만 빌드해서 A 에서 깨진 모듈이 B 에서는 다시 검증되지 않으므로 B 의 통과가 A 의 실패를 대신하지 않는다(ADR 0014 보완 2026-12-09). 실행이 아직 API 에 안 보이는 경우를 놓치지 않으려고, 문서만 바꾼 게 아닌 커밋은 codeql 실행(그런 push 마다 항상 돈다)이 보일 때까지 기다린다. PR 의 `ci-passed` 는 PR 을 main 과 합친 merge 커밋 기준이지만 "브랜치 최신 상태 요구"를 꺼 두어, 머지 사이에 main 이 바뀌면 합친 결과는 main CI 에서 처음 검증된다

## 배포 (`release`)

```
main 머지 → ci: 마지막 배포 이후 main 커밋들의 CI 가 끝나고 통과할 때까지 대기 (실패면 멈춤)
         → plan: 마지막 배포 이후 바뀐 이미지 고르기 (scripts/release-plan.sh) → release-tags.yaml
         → images (amd64·arm64 러너에서 각각, 바뀐 것만): bootJar → GHCR push (<커밋 SHA>-<아키텍처>)
         → manifest: 두 아키텍처를 <커밋 SHA> 하나로 묶고, release-tags.yaml 의 이미지가 모두 있는지 확인
                     → release/eks 에 release 커밋(그 main 커밋 + release-tags.yaml) → EKS 의 ArgoCD 가 sync
```

- 이미지: 서비스 10개 + `frontend` + `connect`, `ghcr.io/<owner>/commerce-saga/<이름>:<커밋 SHA>`. 테스트는 PR CI 와 main CI(`ci` 잡이 통과를 확인)가 돌리므로 bootJar 만
- **바뀐 이미지만 빌드·배포한다** ([ADR 0014](adr/0014-k8s-deployment.md) "바뀐 서비스만 배포"). `plan` 이 **마지막으로 배포된 main 커밋**(release/eks 의 `release-tags.yaml` 에 적힌 `releasedCommit`) → 이번 커밋 사이에 바뀐 경로로 고른다

  | 바뀐 경로 | 다시 빌드하는 이미지 |
  |---|---|
  | `services/<이름>/` | 그 서비스 |
  | `libs/`, `build-logic/`, `gradle/`, `settings.gradle.kts`, `gradle.properties`, `gradlew`, `deploy/docker/service.Dockerfile` | 백엔드 9개 전부 |
  | `frontend/` | frontend |
  | `deploy/docker/connect.Dockerfile` | connect |
  | `release.yml`, `scripts/release-plan.sh` | 전부 |
  | 그 밖(차트 `deploy/` 등) | 없음. release 커밋만 만들어 ArgoCD 가 차트 변경을 sync |

- 바뀐 이미지의 태그 = 이번 main 커밋 해시, 나머지는 이전 태그 그대로. 차트는 이미지별 태그(`image.tags.<이름>`)를 쓰므로 **태그가 바뀐 Deployment 만 롤링**된다. 차트 설정(env 등)이 바뀐 서비스는 이미지와 상관없이 롤링된다
- 직전 커밋이 아니라 마지막 배포 커밋과 비교하므로, 머지가 몰려 중간 실행이 건너뛰어지거나 release 가 실패해도 다음 실행이 그 사이 변경을 모두 잡는다. Actions 수동 실행에서 `all` 을 켜면 전부 다시 빌드한다
- 이미지는 linux/amd64 + linux/arm64 멀티 아키텍처. 아키텍처마다 그 아키텍처 러너(`ubuntu-latest`, `ubuntu-24.04-arm`)에서 네이티브로 빌드한다. 노드(x86, Graviton)는 자기 CPU 에 맞는 쪽을 받는다 ([ADR 0014](adr/0014-k8s-deployment.md) 멀티 아키텍처)
- `release-tags.yaml` 의 모든 이미지가 두 아키텍처로 GHCR 에 있는지 확인한 뒤에만 `release/eks` 를 옮긴다. 그래서 이미지가 없는 커밋은 배포되지 않는다
- release 커밋은 부모가 (이전 release 커밋, 이번 main 커밋)이라 `release/eks` 는 force push 없이 앞으로만 간다. `git log --first-parent origin/release/eks` 가 배포 이력이다
- EKS 의 ArgoCD 는 `release/eks` 를 본다(`deploy/argocd/eks/root.yaml`). `release-tags.yaml` 은 apps 차트(`templates/commerce-saga.yaml`)가 `.Files` 로 직접 읽어서 이미 등록된 root 를 다시 apply 하지 않아도 된다. CI 에는 클러스터 권한이 없다
- 머지가 몰리면 한 번에 하나씩 돈다. 대기 중인 실행은 GitHub 가 최신 것 하나만 남긴다(건너뛴 커밋의 변경은 다음 실행에 포함된다)
- main CI 가 실패하면 같은 워크플로가 뒤 커밋에서 통과할 때까지 release 가 멈춘다(backend 는 실패한 커밋이 범위에 남아 있는 동안). 일시 실패면 그 CI 를 다시 돌려(Re-run failed jobs) 통과시키면 `release-retry` 가 release 를 다시 돌린다(마지막 release 가 실패했고, 대기·실행 중인 release 가 없고, main 최신이 아직 배포되지 않았을 때. release 가 main push 로만 돌아 예전에는 다음 머지나 손으로 다시 돌려야 했다). `release-retry` 가 띄운 release 는 GITHUB_TOKEN 이 시작한 실행이라 끝나도 `deploy-ec2`(`workflow_run`)가 뜨지 않아서, release 의 마지막 단계가 `deploy-ec2` 를 직접 띄운다(2026-12-22 이 빈틈으로 EC2 배포를 손으로 돌렸다). backend 를 뒤 커밋이 고쳤다면 고친 커밋의 CI 통과를 확인하고 Actions 에서 release 를 수동 실행하며 `ci_from` = 고친 커밋(그 커밋부터만 판정)
- 로컬·CI 검증용 ArgoCD(`deploy/argocd/root.yaml`)는 `main` 을 보고 `image.tags` 없이 공통 태그를 쓴다. 자세한 구성은 [deploy/README.md](../deploy/README.md), 결정은 [ADR 0014](adr/0014-k8s-deployment.md)

**롤백**: 옛 release 커밋으로 브랜치를 되돌린다. 그 커밋의 `release-tags.yaml` 이 가리키는 이미지가 GHCR 에 남아 있다.

```bash
git log --first-parent --oneline origin/release/eks     # release 커밋 목록
git push origin <옛 release 커밋>:refs/heads/release/eks --force
```

되돌린 뒤 다음 release 는 그 옛 release 커밋을 기준으로 비교한다(되돌린 사이의 변경도 다시 빌드한다).

## 알림 (`notify` → Discord)

채널(웹훅)은 둘이다. 사람이 바로 손대야 하는 것과 진행 상황만 보내고, PR 의 체크 하나하나는 보내지 않는다.

| 채널 (저장소 시크릿) | 보내는 것 |
|---|---|
| `DISCORD_WEBHOOK_MAIN` | main push·매일·수동 실행의 워크플로 실패(실패한 잡, 실행 링크), `release` 성공(배포된 커밋 → `release/eks`) |
| `DISCORD_WEBHOOK_PR` | PR 열림·머지·닫힘(draft 제외), PR 의 `ci` 실패(실패한 잡), `ci` 가 성공했고 실제로 돌린 검사가 있을 때 "모든 체크 통과"(docs·md 만 바뀐 PR 은 보내지 않음) |

- 웹훅 URL 은 저장소 시크릿에만 둔다(URL 만 있으면 누구나 그 채널에 쓸 수 있다). 없으면 그 채널 알림만 건너뛴다. 넣기: `gh secret set DISCORD_WEBHOOK_MAIN` (값은 입력창으로)
- 실패 알림 앞의 멘션(`@here`, `<@&역할ID>`)은 저장소 변수 `DISCORD_FAILURE_MENTION` (선택)
- "모든 체크 통과"는 PR 의 `ci` 실행이 성공으로 끝날 때 그 실행의 잡을 조회해, 판정 잡(`changes`, `ci-passed`) 말고 성공한 잡이 있으면 보낸다. 알림일 뿐 머지 판정에는 쓰지 않는다
- `workflow_run` 은 main 에 있는 `notify.yml` 기준으로 돈다. 이 파일을 바꾼 PR 은 머지 뒤부터 적용된다
- 포크 PR 은 알리지 않는다(PR 이벤트는 시크릿이 없고, 워크플로 결과는 PR 번호가 비어 있다). 운영 경보(Alertmanager → Discord)는 별도 웹훅이라 채널을 나누는 편이 낫다

### EKS 배포 결과 (ArgoCD Notifications → Discord)

`release` 성공 알림은 `release/eks` 에 커밋을 얹은 시점이다. 클러스터에 실제로 반영됐는지는 클러스터 안의 ArgoCD 가 보낸다
(CI 에는 클러스터 권한이 없다). 설정은 [deploy/argocd/notifications.yaml](../deploy/argocd/notifications.yaml), 구독은 `commerce-saga` Application 에만 건다(root 까지 걸면 release 마다 두 번 온다).

| 트리거 | 언제 | 내용 |
|---|---|---|
| `on-deployed` | 새 revision 이 sync 되고 Healthy (revision 마다 한 번) | "ArgoCD 배포 완료", release 커밋 링크 |
| `on-sync-failed` | sync 실패(재시도 20번까지 끝남) | 단계, revision, ArgoCD 메시지 |
| `on-health-degraded` | Application 이 Degraded | revision, health |

- 웹훅 URL 은 저장소가 아니라 클러스터 Secret `argocd/argocd-notifications-secret` 의 `discord-webhook-url` 에 둔다. 넣고 켜기: `read -rs ARGOCD_DISCORD_WEBHOOK && export ARGOCD_DISCORD_WEBHOOK && scripts/eks-argocd.sh` (Secret 이 있으면 다음 실행부터는 주지 않아도 켜진 채)
- 채널은 `DISCORD_WEBHOOK_MAIN` 과 같은 웹훅을 써도 된다(release 성공 → 배포 완료가 이어서 온다)
- CI(`k8s` 의 argocd 잡)는 같은 설정으로 켜고 Discord 대신 클러스터 안 수신 Pod 로 보내, 배포 완료 알림이 JSON 으로 오고 revision 이 맞는지 본다

## Dependabot

`.github/dependabot.yml`. 매주 Gradle(루트·`build-logic`, Spring 묶음과 나머지 묶음), `frontend/` npm(런타임 묶음과 개발 도구 묶음), GitHub Actions, `infra/` docker-compose 이미지(PostgreSQL 메이저 제외) 업데이트 PR 을 연다. Dependabot 이 push 한 커밋에는 secret 이 전달되지 않아 Codex 재리뷰 요청은 건너뛴다.

Dockerfile 베이스 이미지(`eclipse-temurin:25-jre`, `node:26-alpine`)는 대상에 넣지 않았다. 메이저 태그라 이미지를 다시 빌드할 때마다 최신 패치를 받는다.
