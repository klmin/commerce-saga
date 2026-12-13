#!/bin/sh
# Loki·Tempo 의 S3 버킷이 없으면 만든다 (ADR 0040). compose 의 obs-bucket-init, 차트의 loki·tempo initContainer 가 같이 쓴다(amazon/aws-cli 이미지)
# product-service 의 ensureBucket 과 같다: 404 일 때만 만들고, 이미 있거나 확인할 권한이 없으면 그대로 둔다
#   OBS_BUCKET · OBS_S3_ENDPOINT · OBS_S3_INSECURE · AWS_REGION (+ 키 또는 인스턴스 역할·IRSA)
set -eu

scheme=https; [ "$OBS_S3_INSECURE" = true ] && scheme=http
export AWS_ENDPOINT_URL="$scheme://$OBS_S3_ENDPOINT"

# 저장소가 막 뜨는 중이면(연결 거절) 잠시 기다린다
i=0
while :; do
  if out=$(aws s3api head-bucket --bucket "$OBS_BUCKET" 2>&1); then echo "버킷 $OBS_BUCKET 있음"; exit 0; fi
  case "$out" in
    *"(404)"*) break ;;
    *"Could not connect"*|*"Connection refused"*|*EndpointConnectionError*)
      i=$((i + 1)); [ "$i" -lt 60 ] || { echo "$out"; exit 1; }; sleep 2 ;;
    *) echo "버킷 $OBS_BUCKET 을 확인하지 못해 있는 것으로 보고 진행: $out"; exit 0 ;;
  esac
done

location=""; [ "$AWS_REGION" = us-east-1 ] || location="--create-bucket-configuration LocationConstraint=$AWS_REGION"
# 동시에 만들어 내가 먼저 만든 것이면 그대로 쓴다
# shellcheck disable=SC2086 # location 은 비었거나 두 낱말
if ! out=$(aws s3api create-bucket --bucket "$OBS_BUCKET" $location 2>&1); then
  case "$out" in *BucketAlreadyOwnedByYou*) ;; *) echo "$out"; exit 1 ;; esac
fi
echo "버킷 $OBS_BUCKET 만듦"
