#!/usr/bin/env bash
# scripts/pr-results.sh 판정 테스트. 임시 git 저장소와 가짜 gh 로 돈다: bash scripts/tests/pr-results-test.sh
# shellcheck disable=SC2016  # jq 프로그램
set -euo pipefail
script=$(cd "$(dirname "$0")/.." && pwd)/pr-results.sh
WORK=$(mktemp -d)
trap 'rm -rf "${WORK:?}"' EXIT
export API="$WORK/api"
mkdir "$WORK/bin" "$API"

git init -q -b main "$WORK/repo"
cd "$WORK/repo"
git config user.name test
git config user.email test@example.com
commit() { mkdir -p "$(dirname "$1")"; echo "$2" > "$1"; git add -A; git commit -qm "$1"; git rev-parse HEAD; }
BEFORE=$(commit app 1)
MAIN=$(commit app 2)
TREE=$(git rev-parse "$MAIN^{tree}")
DEPS=$(commit gradle/libs.versions.toml 1)
HEAD=$(printf 'a%.0s' {1..40})
TESTED=$(printf 'b%.0s' {1..40})
OTHER=$(printf 'c%.0s' {1..40})

# 가짜 gh: 경로마다 $API 의 응답 파일. "실패" 면 조회 실패
cat > "$WORK/bin/gh" <<'GH'
#!/usr/bin/env bash
case "$2" in
  */pulls) f=pulls ;;
  */workflows/ci.yml/runs*) f=runs ;;
  */git/commits/bbb*) f=tested ;;
  */git/commits/aaa*) f=head ;;
  */jobs*) f=jobs ;;
  *) exit 1 ;;
esac
echo "$f" >> "$API/calls"
[ "$(cat "$API/$f")" != 실패 ] || exit 1
if [ "${3:-}" = --jq ]; then jq -r "$4" "$API/$f"; else cat "$API/$f"; fi
GH
chmod +x "$WORK/bin/gh"
export PATH="$WORK/bin:$PATH" REPO=o/r ATTEMPTS=2 INTERVAL=0

setup() { # 모두 맞는 기본값
  : > "$API/calls"
  export SHA=$MAIN BEFORE
  jq -n --arg s "$MAIN" --arg h "$HEAD" '[{merged_at: "t", merge_commit_sha: $s, base: {ref: "main"}, head: {sha: $h, repo: {full_name: "o/r"}}}]' > "$API/pulls"
  jq -n --arg h "$HEAD" --arg t "$TESTED" '{workflow_runs: [{id: 1, event: "pull_request", head_sha: $h, head_repository: {full_name: "o/r"},
    status: "completed", conclusion: "success", created_at: "2026-01-01", referenced_workflows: [{sha: $t}, {sha: $t}]}]}' > "$API/runs"
  jq -n --arg b "$BEFORE" --arg h "$HEAD" --arg t "$TREE" '{tree: {sha: $t}, parents: [{sha: $b}, {sha: $h}]}' > "$API/tested"
  jq -n --arg t "$TREE" '{tree: {sha: $t}}' > "$API/head"
  jq -n '{total_count: 4, jobs: [{name: "k8s / kind", conclusion: "success"}, {name: "k8s / argocd", conclusion: "success"},
    {name: "e2e", conclusion: "skipped"}, {name: "ci-passed", conclusion: "success"}]}' > "$API/jobs"
}
change() { local new; new=$(jq "${@:3}" "$2" "$API/$1"); echo "$new" > "$API/$1"; }
expect() { # 설명, 기대하는 passed
  local got
  got=$(bash "$script" 2> "$WORK/log")
  [ "$got" = "passed=$2" ] || { echo "FAIL $1: $got (기대 $2)" >&2; cat "$WORK/log" >&2; exit 1; }
  echo "ok $1 | $(head -1 "$WORK/log")"
}

setup; expect "같은 내용이면 성공한 잡만(건너뛴 잡 제외)" '["ci-passed","k8s / argocd","k8s / kind"]'
setup; change tested '.tree.sha = $o' --arg o "$OTHER"; expect "내용이 다름" '[]'
setup; change tested '.parents[0].sha = $o' --arg o "$OTHER"; expect "PR 이 옛 main 과 합쳐 검사함" '[]'
setup; change tested '.parents[1].sha = $o' --arg o "$OTHER"; expect "다른 head 를 검사함" '[]'
setup; change head '.tree.sha = $o' --arg o "$OTHER"; expect "head 가 뒤처졌으면 head 를 쓰는 argocd 만 다시" '["ci-passed","k8s / kind"]'
for c in failure cancelled; do setup; change runs '.workflow_runs[0].conclusion = $c' --arg c "$c"; expect "PR ci $c" '[]'; done
setup; change runs '.workflow_runs += [.workflow_runs[0] | .conclusion = "failure" | .created_at = "2026-01-02"]'; expect "마지막 실행이 실패" '[]'
setup; change runs '.workflow_runs[0] |= (.status = "in_progress" | .conclusion = null)'; expect "아직 도는 중" '[]'
[ "$(grep -c runs "$API/calls")" = 2 ] || { echo "FAIL 다시 보지 않음" >&2; exit 1; }
setup; change runs '.workflow_runs[0].event = "workflow_dispatch"'; expect "PR 실행이 아님" '[]'
setup; change runs '.workflow_runs = []'; expect "실행 없음" '[]'
setup; change runs '.workflow_runs[0].referenced_workflows = []'; expect "검사한 커밋을 모름" '[]'
setup; change runs '.workflow_runs[0].referenced_workflows[1].sha = $o' --arg o "$OTHER"; expect "검사한 커밋이 둘" '[]'
setup; change pulls '.[0].head.repo.full_name = "x/r"'; expect "포크 PR" '[]'
setup; change pulls '.[0].head.repo = null'; expect "지워진 포크" '[]'
setup; change pulls '[]'; expect "직접 push" '[]'
setup; change pulls '. + .'; expect "PR 이 둘" '[]'
setup; change jobs '.jobs += [{name: "k8s / kind", conclusion: "failure"}] | .total_count = 5'; expect "같은 이름 잡 하나가 실패" '["ci-passed","k8s / argocd"]'
setup; change jobs '.total_count = 200'; expect "잡 목록이 잘림" '[]'
for f in pulls runs tested jobs; do
  for bad in 실패 '<html>' ''; do setup; echo "$bad" > "$API/$f"; expect "$f 응답: '$bad'" '[]'; done
done
setup; echo 실패 > "$API/head"; expect "head 조회 실패" '[]'
setup; SHA=$DEPS; expect "커밋 여러 개를 한 번에 push" '[]'
setup; SHA=$DEPS; BEFORE=$MAIN expect "의존성 정의가 바뀜" '[]'
setup; SHA=$OTHER; expect "커밋이 없음" '[]'
echo "모두 통과"
