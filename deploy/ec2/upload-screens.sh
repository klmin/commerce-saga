#!/usr/bin/env bash
# 화면 정적 파일을 S3 버킷에 올린다 (ADR 0039, deploy-ec2 워크플로가 서버 배포 뒤에 부른다).
#
#   deploy/ec2/upload-screens.sh <버킷> <레지스트리> <release-tags.yaml> [화면...]
#   예) deploy/ec2/upload-screens.sh commerce-saga-screens-123456789012 ghcr.io/klmin/commerce-saga release-tags.yaml web admin auth
#
# - 다시 빌드하지 않고 release 가 GHCR 에 올린 그 이미지(release-tags.yaml 의 태그)에서 /usr/share/nginx/html 을 꺼낸다.
#   EKS·compose 가 도는 파일과 같고, 옛 release 커밋으로 다시 실행하면 롤백이다. 호스트 방식이라 <base href="/"> 그대로 쓴다
# - assets/(해시 붙은 이름)를 먼저 올리고 지우지 않는다: 옛 index.html 을 들고 있는 브라우저가 옛 자산을 받을 수 있게.
#   index.html 등 나머지는 no-cache 로 마지막에 올린다. 새 index.html 이 보이는 순간 새 자산은 이미 있다
# - CloudFront 캐시 정책이 최소 TTL 0 이라 무효화하지 않는다 (deploy/ec2/terraform/cdn.tf)
# - 화면을 S3 에서 낼지는 Terraform screens_on_s3 가 정한다(셋을 한꺼번에, ADR 0042). 여기서는 늘 세 화면을 올려 두어 켜는 순간 파일이 있게 한다
#
# 환경변수: AWS (기본 aws, 테스트에서 바꾼다)
set -euo pipefail

[ $# -ge 3 ] || { sed -n '2,5p' "$0" >&2; exit 2; }
bucket=$1 registry=$2 tags_file=$3
shift 3
screens=("$@")
[ ${#screens[@]} -gt 0 ] || screens=(web admin auth)
aws=${AWS:-aws}

[ -f "$tags_file" ] || { echo "태그 파일이 없다: $tags_file" >&2; exit 1; }

work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT

log() { echo "[$(date +%H:%M:%S)] $*"; }

# release-tags.yaml 의 "      web: <커밋>" (deploy.sh 와 같은 모양)
tag_of() { sed -n "s/^      $1: *\([0-9a-f]*\)\$/\1/p" "$tags_file" | tail -1; }

for screen in "${screens[@]}"; do
  case "$screen" in web|admin|auth) ;; *) echo "모르는 화면: $screen (web·admin·auth)" >&2; exit 1 ;; esac

  tag=$(tag_of "$screen")
  [ -n "$tag" ] || { echo "$tags_file 에 $screen 태그가 없다" >&2; exit 1; }
  image="$registry/$screen:$tag"
  dir="$work/$screen"

  log "$screen: $image"
  docker pull --quiet "$image" > /dev/null
  cid=$(docker create "$image")
  docker cp --quiet "$cid:/usr/share/nginx/html" "$dir"
  docker rm "$cid" > /dev/null
  # nginx 기본 이미지에 들어 있는 오류 페이지(우리 빌드가 아님)
  rm -f "$dir/50x.html"
  [ -f "$dir/index.html" ] || { echo "$image 에 index.html 이 없다" >&2; exit 1; }
  grep -q '<base href="/"' "$dir/index.html" || { echo "$image 의 index.html 이 호스트 방식(<base href=\"/\">)이 아니다" >&2; exit 1; }

  dest="s3://$bucket/$screen"
  # 1. 자산: 이름이 내용 해시라 같은 이름이면 같은 파일 → 크기만 보고 새 것만 올린다. 지우지 않는다
  if [ -d "$dir/assets" ]; then
    "$aws" s3 sync "$dir/assets" "$dest/assets" --size-only --no-progress \
      --cache-control "public, max-age=31536000, immutable"
  fi
  # 2. 그 밖의 파일(파비콘 등): 이름이 그대로라 늘 덮어쓴다
  "$aws" s3 cp "$dir" "$dest" --recursive --no-progress \
    --exclude "assets/*" --exclude "index.html" --cache-control "no-cache"
  # 3. 마지막에 index.html
  "$aws" s3 cp "$dir/index.html" "$dest/index.html" --no-progress \
    --cache-control "no-cache" --content-type "text/html; charset=utf-8"
  log "$screen 완료"
done
