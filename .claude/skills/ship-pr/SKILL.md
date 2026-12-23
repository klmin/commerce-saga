---
name: ship-pr
description: 이 저장소에서 작업을 PR 로 올리고 머지까지 가져가는 절차. 브랜치·커밋·바뀐 모듈 검증·PR 본문·Codex/CI 확인·머지 조건·PROGRESS 갱신. 커밋하거나 PR 을 열거나 머지할 때 쓴다.
---

# PR 올리기·머지

규칙의 원본은 [AGENTS.md](../../../AGENTS.md) "Git / PR" 과 [docs/PROGRESS.md](../../../docs/PROGRESS.md) 0절이다. 여기는 순서만 적는다. 둘이 다르면 원본을 따른다.

## 1. 브랜치·커밋

- main 에서 `feat/`·`fix/`·`refactor/`·`chore/`·`docs/`·`test/`·`ci/` 브랜치. PR 하나에 목적 하나
- 커밋 작성자 `klmin`, Conventional Commits, 설명은 한국어, scope 는 서비스·모듈 이름 (`feat(order): …`)
- Claude attribution 은 넣지 않는다 (훅 `guard-attribution.sh` 가 막는다)

## 2. 바뀐 것만 검증

| 바뀐 곳 | 돌릴 것 |
|---|---|
| `services/<x>`, `libs/*` | `./gradlew spotlessApply`(포맷) 뒤 `./gradlew :services:<x>:build` (libs 면 그것을 쓰는 서비스도) |
| `frontend/` | `pnpm -C frontend lint`, `typecheck`, `test`, `format:check` |
| `deploy/ec2/terraform` | `terraform fmt -recursive -check`, `terraform -chdir=deploy/ec2/terraform test` |
| `deploy/helm` | `helm lint deploy/helm/commerce-saga` |
| compose 파일 | `docker compose -f <파일> config` |
| `scripts/*.sh`, `deploy/**/*.sh` | `shellcheck` |
| `.github/workflows` | `actionlint` |

Docker 가 없으면 Testcontainers 테스트는 skip 된다. 그 몫은 CI 결과로 확인한다.

## 3. PR

- 본문은 `.github/PULL_REQUEST_TEMPLATE.md` 의 `## Summary`(왜, 1~2줄)·`## Notes`(확인 방법, 범위 밖·남은 일)
- Saga·outbox·멱등·소유권·인증에 닿으면 push 전에 서브에이전트 `consistency-reviewer` 로 한 번 본다 (Codex 왕복을 줄이는 용도, 머지 조건은 그대로)

## 4. 머지 조건 (셋 다)

1. CI: `gh pr checks <번호>` 전부 pass (집계 체크 `ci-passed`)
2. Codex: **마지막 커밋**에 대한 `chatgpt-codex-connector[bot]` 결과가 지적 없음 ("Reviewed commit" 이 head sha 와 같은지 본다). 지적이 오면 고쳐 push → 재리뷰는 자동
3. 사용자가 머지하라고 했다

그 뒤 squash 머지(`gh pr merge <번호> --squash --delete-branch`, head sha 를 고정하려면 REST `PUT pulls/<번호>/merge` 에 `sha`).

## 5. 머지 후

- 다음 PR 에서 PROGRESS 3절 PR 표와 맨 위 "마지막 갱신·현재 위치" 를 갱신한다
- main 머지는 release 를 돌린다([docs/ci-cd.md](../../../docs/ci-cd.md)). EC2·EKS 에 바로 영향이 가는 PR 은 사용자가 정한 시점에만 머지한다
