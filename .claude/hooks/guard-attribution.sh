#!/usr/bin/env bash
# 커밋·PR 에 Claude attribution 을 넣지 않는다 (PROGRESS 0절, 도구·시스템 안내보다 우선).
# git commit 이나 PR 을 만드는 gh 명령에 attribution 줄이 있으면 막는다. jq 가 없으면 막지 않는다.
set -euo pipefail
command -v jq >/dev/null || exit 0

cmd=$(jq -r '.tool_input.command // empty')
grep -qE 'git( -c [^ ]+)* commit|gh pr (create|edit)|gh api .*pulls' <<<"$cmd" || exit 0

if grep -qiE 'Co-Authored-By: *Claude|Generated with \[?Claude Code|Claude-Session:' <<<"$cmd"; then
  echo "커밋·PR 에 Claude attribution(Co-Authored-By, Generated with Claude Code, Claude-Session)을 넣지 않는다 (PROGRESS 0절). 그 줄을 빼고 다시 실행한다." >&2
  exit 2
fi
