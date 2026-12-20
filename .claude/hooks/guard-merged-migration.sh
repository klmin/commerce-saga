#!/usr/bin/env bash
# 머지된 Flyway 마이그레이션은 고치지 않는다 (AGENTS.md). 이미 origin/main 에 있는 V*.sql 의 수정을 막는다.
# 새 마이그레이션(아직 main 에 없는 파일)은 그대로 둔다. jq·git 이 없으면 막지 않는다.
set -euo pipefail
command -v jq >/dev/null && command -v git >/dev/null || exit 0

file=$(jq -r '.tool_input.file_path // empty')
[[ $file == */db/migration/V*.sql ]] || exit 0

root=${CLAUDE_PROJECT_DIR:-$(git rev-parse --show-toplevel)}
rel=${file#"$root"/}

if git -C "$root" cat-file -e "origin/main:$rel" 2>/dev/null; then
  echo "머지된 마이그레이션($rel)은 고치지 않는다. 다음 번호로 V{n}__설명.sql 을 새로 만든다 (AGENTS.md)." >&2
  exit 2
fi
