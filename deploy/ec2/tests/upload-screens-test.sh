#!/usr/bin/env bash
# upload-screens.sh 를 S3 호환 저장소(RustFS, 로컬 개발과 같은 이미지)에 실제로 돌려 확인한다 (ADR 0039, CI screens)
#
#   deploy/ec2/tests/upload-screens-test.sh <release-tags.yaml> [레지스트리]
#
# - 업로드한 객체의 Cache-Control·Content-Type, 50x.html 제외
# - 다시 올려도 자산을 지우지 않음(옛 index.html 이 가리키는 자산이 남음)
# 키는 로컬 RustFS 전용 값이다
set -euo pipefail

[ $# -ge 1 ] || { sed -n '4p' "$0" >&2; exit 2; }
tags_file=$1
registry=${2:-ghcr.io/klmin/commerce-saga}
here=$(cd "$(dirname "$0")" && pwd)
bucket=screens-test
name=screens-test-rustfs-$$

export AWS_ACCESS_KEY_ID=rustfs-local AWS_SECRET_ACCESS_KEY=rustfs-local-secret AWS_DEFAULT_REGION=us-east-1
docker run -d --rm --name "$name" -p 127.0.0.1::9000 \
  -e RUSTFS_ACCESS_KEY="$AWS_ACCESS_KEY_ID" -e RUSTFS_SECRET_KEY="$AWS_SECRET_ACCESS_KEY" \
  rustfs/rustfs:1.0.7 > /dev/null
trap 'docker rm -f "$name" > /dev/null 2>&1 || true' EXIT
AWS_ENDPOINT_URL="http://$(docker port "$name" 9000/tcp | head -1)"
export AWS_ENDPOINT_URL

for _ in $(seq 60); do aws s3 ls > /dev/null 2>&1 && break; sleep 1; done
aws s3 mb "s3://$bucket" > /dev/null

fail=0
check() { # 설명, 기대, 실제
  if [ "$2" = "$3" ]; then echo "  ok  $1"; else echo "  FAIL $1: 기대 '$2', 실제 '$3'"; fail=1; fi
}
head_of() { aws s3api head-object --bucket "$bucket" --key "$1" --query "$2" --output text 2>/dev/null || echo "(없음)"; }

"$here/../upload-screens.sh" "$bucket" "$registry" "$tags_file"

for screen in web admin auth; do
  echo "$screen"
  check "index.html Cache-Control" "no-cache" "$(head_of "$screen/index.html" CacheControl)"
  check "index.html Content-Type" "text/html; charset=utf-8" "$(head_of "$screen/index.html" ContentType)"
  # shellcheck disable=SC2016 # JMESPath 의 `.js` 는 셸 값이 아니다
  asset=$(aws s3api list-objects-v2 --bucket "$bucket" --prefix "$screen/assets/" --query 'Contents[?ends_with(Key, `.js`)].Key | [0]' --output text)
  check "자산 있음" "true" "$([ "$asset" != None ] && echo true || echo false)"
  check "자산 Cache-Control" "public, max-age=31536000, immutable" "$(head_of "$asset" CacheControl)"
  check "자산 Content-Type" "true" "$(head_of "$asset" ContentType | grep -qE '^(text|application)/javascript' && echo true || echo false)"
  others=$(aws s3api list-objects-v2 --bucket "$bucket" --prefix "$screen/" --query 'Contents[].Key' --output text | tr '\t' '\n' | grep -v -e '/assets/' -e '/index.html$' || true)
  for key in $others; do check "$key Cache-Control" "no-cache" "$(head_of "$key" CacheControl)"; done
  check "50x.html 안 올림" "(없음)" "$(head_of "$screen/50x.html" ContentLength)"
done

echo "다시 올려도 옛 자산은 남는다"
echo "old" | aws s3 cp - "s3://$bucket/web/assets/index-old.js" > /dev/null
"$here/../upload-screens.sh" "$bucket" "$registry" "$tags_file" web
check "옛 자산" "4" "$(head_of web/assets/index-old.js ContentLength)"

if [ "$fail" != 0 ]; then echo "실패"; exit 1; fi
echo "통과"
