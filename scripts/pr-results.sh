#!/usr/bin/env bash
# main push: 머지된 PR 의 CI 가 이 커밋과 똑같은 내용을 이미 통과시켰는지 본다 (.github/workflows/pr-results.yml, docs/ci-cd.md "main 에서 다시 돌지 않는 경우")
#
# 입력(env)  REPO(owner/name), SHA(이번 main 커밋), BEFORE(push 직전 main 커밋). 저장소는 부모 커밋까지 checkout 돼 있어야 한다
#            ATTEMPTS·INTERVAL  PR 실행이 막 끝나는 중이거나 API 에 아직 안 보일 때 다시 보는 횟수·간격(초)
# 출력       passed=<PR 에서 통과했고 main 에서 다시 돌 필요가 없는 잡 이름 JSON 배열>. 하나라도 확인하지 못하면 [] (= 전부 돈다)
#
# 통과로 치는 조건 (모두)
# 1. 커밋 하나짜리 push 이고(squash) 부모가 push 직전 main
# 2. 의존성 정의가 그대로 (바뀌었으면 main 에서 돌아야 다른 PR 이 쓸 캐시가 새로 저장된다)
# 3. 그 커밋으로 머지된 이 저장소의 PR 하나 (포크 제외)
# 4. PR head 의 마지막 ci 실행이 pull_request 로 돌아 성공
# 5. 그 실행이 checkout 한 커밋(refs/pull/N/merge 의 그때 커밋)이 push 직전 main + PR head 를 합친 것이고 tree 가 이번 커밋과 같다
# 6. 그 실행에서 잡이 success (skipped 는 통과가 아니다)
set -uo pipefail

: "${REPO:?}" "${SHA:?}" "${BEFORE:?}"
ATTEMPTS=${ATTEMPTS:-6}
INTERVAL=${INTERVAL:-10}
# merge 커밋이 아니라 PR head 를 checkout 하는 잡 (k8s.yml 의 REVISION) → head 의 tree 도 같아야 한다
HEAD_JOBS='["k8s / argocd"]'
DEPENDENCIES='(^|/)(gradle/|build-logic/|gradlew$|gradle\.properties$|[^/]+\.gradle\.kts$|package\.json$|pnpm-(lock|workspace)\.yaml$)'

no() { echo "전부 돌린다: $*" >&2; return 1; }
later() { echo "아직 모름: $*" >&2; return 2; }
is_sha() { [[ $1 =~ ^[0-9a-f]{40}$ ]]; }

# 0 = passed 를 출력, 1 = 다시 돌려야 함, 2 = 잠시 뒤 다시 본다
decide() {
  local tree parents changed prs head runs run id tested commit head_tree jobs skip='[]'

  tree=$(git rev-parse -q --verify "$SHA^{tree}") || { no "커밋을 읽지 못함"; return; }
  parents=$(git log -1 --format=%P "$SHA") || { no "부모 커밋을 읽지 못함"; return; }
  [ "$parents" = "$BEFORE" ] || { no "커밋 하나짜리 push 가 아님"; return; }
  changed=$(git diff --no-renames --name-only "$BEFORE" "$SHA") || { no "바뀐 파일을 읽지 못함"; return; }
  ! grep -qE "$DEPENDENCIES" <<< "$changed" || { no "의존성 정의가 바뀜"; return; }

  prs=$(gh api "repos/$REPO/commits/$SHA/pulls") || { later "PR 조회 실패"; return; }
  prs=$(jq -ce --arg sha "$SHA" --arg repo "$REPO" '
    [.[] | select(.merged_at != null and .merge_commit_sha == $sha and .base.ref == "main" and .head.repo.full_name == $repo) | .head.sha]' \
    <<< "$prs") || { no "PR 응답을 읽지 못함"; return; }
  [ "$(jq length <<< "$prs")" = 1 ] || { later "이 커밋으로 머지된 이 저장소의 PR 이 하나가 아님"; return; }
  head=$(jq -r '.[0]' <<< "$prs")
  is_sha "$head" || { no "PR head 를 모름"; return; }

  runs=$(gh api "repos/$REPO/actions/workflows/ci.yml/runs?event=pull_request&head_sha=$head&per_page=100") || { later "ci 실행 조회 실패"; return; }
  run=$(jq -c --arg repo "$REPO" --arg head "$head" '
    [.workflow_runs[] | select(.event == "pull_request" and .head_sha == $head and .head_repository.full_name == $repo)]
    | max_by(.created_at) // empty
    | {id, status, conclusion, tested: ([.referenced_workflows[]?.sha] | unique)}' <<< "$runs") || { no "ci 응답을 읽지 못함"; return; }
  [ -n "$run" ] || { no "PR 의 ci 실행이 없음"; return; }
  [ "$(jq -r .status <<< "$run")" = completed ] || { later "PR 의 ci 가 아직 끝나지 않음"; return; }
  [ "$(jq -r .conclusion <<< "$run")" = success ] || { no "PR 의 ci 가 성공이 아님"; return; }
  id=$(jq -r .id <<< "$run")

  # ./ 로 부른 워크플로의 커밋 = 그 실행의 github.sha = checkout 이 받은 merge 커밋
  [ "$(jq '.tested | length' <<< "$run")" = 1 ] || { no "PR 이 검사한 커밋을 하나로 정하지 못함"; return; }
  tested=$(jq -r '.tested[0]' <<< "$run")
  is_sha "$tested" || { no "PR 이 검사한 커밋을 모름"; return; }
  commit=$(gh api "repos/$REPO/git/commits/$tested") || { later "검사한 커밋 조회 실패"; return; }
  [ "$(jq -r '[.parents[].sha] | join(" ")' <<< "$commit")" = "$BEFORE $head" ] || { no "PR 이 검사한 뒤 main 이 바뀜"; return; }
  [ "$(jq -r .tree.sha <<< "$commit")" = "$tree" ] || { no "PR 이 검사한 내용과 다름"; return; }

  head_tree=$(gh api "repos/$REPO/git/commits/$head" --jq .tree.sha) || { later "PR head 조회 실패"; return; }
  [ "$head_tree" = "$tree" ] || skip=$HEAD_JOBS
  jobs=$(gh api "repos/$REPO/actions/runs/$id/jobs?filter=latest&per_page=100") || { later "잡 조회 실패"; return; }
  # 같은 이름이 여럿이면 모두 성공이어야 한다
  jq -ce --argjson skip "$skip" '
    if .total_count != (.jobs | length) then error("잡 목록이 잘림") else . end
    | [.jobs | group_by(.name)[] | select(all(.[]; .conclusion == "success")) | .[0].name] - $skip' <<< "$jobs" \
    || { no "잡 응답을 읽지 못함"; return; }
}

passed='[]'
for attempt in $(seq "$ATTEMPTS"); do
  out=$(decide)
  case $? in
    0) passed=$out; break ;;
    2) [ "$attempt" = "$ATTEMPTS" ] || sleep "$INTERVAL" ;;
    *) break ;;
  esac
done
echo "PR 에서 이미 통과: $passed" >&2
echo "passed=$passed"
