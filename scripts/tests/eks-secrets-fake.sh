#!/usr/bin/env bash
# EKS 비밀값 경로(ADR 0065)를 AWS 없이 확인할 때 쓰는 commerce-saga 차트 값(JSON). 파라미터 스토어 대신 ESO 의 가짜 저장소에
# 무작위 값을 넣는다: scripts/tests/eks-secrets-fake.sh > values.json
set -euo pipefail
cd "$(dirname "$0")/../.."

names=$(helm template commerce deploy/helm/commerce-saga -s templates/external-secrets.yaml \
  --set externalSecrets.enabled=true --set externalSecrets.provider.aws.service=ParameterStore | sed -n 's/^ *key: //p')
for name in $names; do
  case $name in
    *-key) value=$(openssl genpkey -quiet -algorithm RSA -pkeyopt rsa_keygen_bits:2048) ;;
    *) value=$(openssl rand -hex 32) ;;
  esac
  jq -n --arg key "$name" --arg value "$value" '{$key, $value}'
done | jq -s '{externalSecrets: {enabled: true, provider: {fake: {data: .}}}}'
