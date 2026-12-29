{{/* 이미지 태그: image.tags.<이름> 이 있으면 그것(EKS release 가 바뀐 이미지만 새 태그로 준다), 없으면 공통 image.tag */}}
{{- define "commerce.imageTag" -}}
{{- index (.root.Values.image.tags | default dict) .name | default .root.Values.image.tag -}}
{{- end -}}

{{- define "commerce.image" -}}
{{- $img := printf "%s/%s:%s" .root.Values.image.repositoryPrefix .name (include "commerce.imageTag" .) -}}
{{- if .root.Values.image.registry -}}
{{- printf "%s/%s" .root.Values.image.registry $img -}}
{{- else -}}
{{- $img -}}
{{- end -}}
{{- end -}}

{{- define "commerce.labels" -}}
app.kubernetes.io/name: {{ .name }}
app.kubernetes.io/part-of: commerce-saga
app.kubernetes.io/managed-by: {{ .root.Release.Service }}
{{- end -}}

{{/* 서비스 DB 계정마다 <DB>_DB_PASSWORD (Postgres 가 외부에서 받은 비밀번호로 계정을 만들 때, templates/postgres.yaml) */}}
{{- define "commerce.dbPasswordEnv" -}}
{{- range $name, $svc := .Values.services }}
{{- if $svc.db }}
- name: {{ upper $svc.db }}_DB_PASSWORD
  valueFrom:
    secretKeyRef: { name: {{ $name }}-db, key: password }
{{- end }}
{{- end }}
{{- end -}}

{{- define "commerce.kafkaBootstrap" -}}
{{ .Release.Name }}-kafka-bootstrap:9092
{{- end -}}

{{/* alloy 가 메트릭을 긁을 서비스 (config.alloy 의 METRICS_SERVICE_TARGETS). compose 와 같은 라벨, 주소만 클러스터 Service */}}
{{- define "commerce.metricsServiceTargets" -}}
{{- $targets := list }}
{{- range $name, $svc := .Values.services }}
{{- $targets = append $targets (dict "__address__" (printf "%s:%v" $name $svc.port) "service" $name) }}
{{- end }}
{{- toJson $targets }}
{{- end -}}

{{/* k8s 에만 있는 수집 (alloy 가 config.alloy 와 같은 폴더에서 읽는다). 노드 kubelet 의 컨테이너 지표(cAdvisor):
     메모리·limit·CPU·OOM, kubelet 의 PVC 사용량. 이 namespace 것만, 쓰는 지표만 남긴다(경보 ContainerMemoryNearLimit, 대시보드).
     노드마다 대상 하나라 config.alloy 와 같이 clustering 으로 Alloy 끼리 나눠 긁는다 (ADR 0041) */}}
{{- define "commerce.kubernetesAlloy" -}}
discovery.kubernetes "nodes" {
  role = "node"
}

// API 서버의 노드 프록시로 읽는다(노드 IP·kubelet 인증서를 몰라도 된다). 권한은 ClusterRole alloy
discovery.relabel "cadvisor" {
  targets = discovery.kubernetes.nodes.targets

  rule {
    target_label = "__address__"
    replacement  = "kubernetes.default.svc:443"
  }

  rule {
    source_labels = ["__meta_kubernetes_node_name"]
    target_label  = "__metrics_path__"
    replacement   = "/api/v1/nodes/${1}/proxy/metrics/cadvisor"
  }

  rule {
    source_labels = ["__meta_kubernetes_node_name"]
    target_label  = "node"
  }
}

prometheus.scrape "cadvisor" {
  targets           = discovery.relabel.cadvisor.output
  job_name          = "cadvisor"
  scheme            = "https"
  bearer_token_file = "/var/run/secrets/kubernetes.io/serviceaccount/token"
  scrape_interval   = "15s"
  forward_to        = [prometheus.relabel.cadvisor.receiver]

  clustering {
    enabled = true
  }

  tls_config {
    ca_file = "/var/run/secrets/kubernetes.io/serviceaccount/ca.crt"
  }
}

prometheus.relabel "cadvisor" {
  forward_to = [prometheus.remote_write.default.receiver]

  rule {
    source_labels = ["namespace"]
    regex         = "{{ .Release.Namespace }}"
    action        = "keep"
  }

  rule {
    source_labels = ["__name__"]
    regex         = "container_(memory_working_set_bytes|spec_memory_limit_bytes|cpu_usage_seconds_total|oom_events_total)"
    action        = "keep"
  }
}

// PVC 디스크 사용량(Kafka·Postgres 등). cAdvisor 가 아니라 kubelet 자신의 /metrics 에 있다
discovery.relabel "kubelet" {
  targets = discovery.kubernetes.nodes.targets

  rule {
    target_label = "__address__"
    replacement  = "kubernetes.default.svc:443"
  }

  rule {
    source_labels = ["__meta_kubernetes_node_name"]
    target_label  = "__metrics_path__"
    replacement   = "/api/v1/nodes/${1}/proxy/metrics"
  }

  rule {
    source_labels = ["__meta_kubernetes_node_name"]
    target_label  = "node"
  }
}

prometheus.scrape "kubelet" {
  targets           = discovery.relabel.kubelet.output
  job_name          = "kubelet"
  scheme            = "https"
  bearer_token_file = "/var/run/secrets/kubernetes.io/serviceaccount/token"
  scrape_interval   = "30s"
  forward_to        = [prometheus.relabel.kubelet.receiver]

  clustering {
    enabled = true
  }

  tls_config {
    ca_file = "/var/run/secrets/kubernetes.io/serviceaccount/ca.crt"
  }
}

prometheus.relabel "kubelet" {
  forward_to = [prometheus.remote_write.default.receiver]

  rule {
    source_labels = ["namespace"]
    regex         = "{{ .Release.Namespace }}"
    action        = "keep"
  }

  rule {
    source_labels = ["__name__"]
    regex         = "kubelet_volume_stats_(used|capacity)_bytes"
    action        = "keep"
  }
}
{{- end -}}

{{/* 화면·인증 공개 주소 (설계 문서 7-3·7-4). edge 를 켤 때만 쓴다. 끝 / 없는 주소들을 JSON 으로:
     web·admin·auth(= AUTH_ISSUER), adminClientHost(호스트 방식만), webHome·adminHome(로그인 뒤·로그아웃 뒤 기본으로 갈 곳),
     webPostLogout(SAS 에 등록하는 gateway-web 의 로그아웃 뒤 주소. 경로 방식은 관리자 화면도 gateway-web 이라 /admin/ 도), secure */}}
{{- define "commerce.publicUrls" -}}
{{- $e := .Values.edge -}}
{{- if and (eq $e.mode "path") (not $e.path.url) -}}
{{- /* 공개 주소를 아직 모른다(EKS 처음 배포: LB 가 생겨야 주소를 안다). edge·화면은 띄우고 로그인 설정만 뺀다 → 빈 값 */ -}}
{}
{{- else if eq $e.mode "path" -}}
{{- $base := $e.path.url | trimSuffix "/" -}}
{{- dict "web" $base "admin" (printf "%s/admin" $base) "auth" (printf "%s/auth" $base)
      "adminClientHost" "" "webHome" "/" "adminHome" "/admin/"
      "webPostLogout" (printf "%s/,%s/admin/" $base $base)
      "secure" (hasPrefix "https://" $base) | toJson -}}
{{- else if eq $e.mode "host" -}}
{{- $web := required "edge.mode=host 면 edge.host.web 이 필요하다" $e.host.web | trimSuffix "/" -}}
{{- $admin := required "edge.mode=host 면 edge.host.admin 이 필요하다" $e.host.admin | trimSuffix "/" -}}
{{- $auth := required "edge.mode=host 면 edge.host.auth 가 필요하다" $e.host.auth | trimSuffix "/" -}}
{{- dict "web" $web "admin" $admin "auth" $auth
      "adminClientHost" (lower (urlParse $admin).host) "webHome" (printf "%s/" $web) "adminHome" (printf "%s/" $admin)
      "webPostLogout" (printf "%s/" $web)
      "secure" (hasPrefix "https://" $web) | toJson -}}
{{- else -}}
{{- fail (printf "edge.mode 는 host 또는 path 다: %s" $e.mode) -}}
{{- end -}}
{{- end -}}

{{/*
edge 가 서버로 보내는 경로 (설계 문서 7-1). 그 밖은 화면이다. Envoy(edge.yaml)와 ALB(edge-alb.yaml)가 같이 쓴다.
/logout 은 정확히만 연다(여기 없음): 그 아래 /logout/connect/back-channel/* 은 auth-service 가 내부로 부르는 주소다 (ADR 0034).
sas = SAS 표준 엔드포인트 + 로그인·가입 처리 + CSRF + 로그인 기기 API + 계정(이메일 코드) API
*/}}
{{- define "commerce.edgePaths" -}}
{{- dict
      "scg" (list "/api" "/oauth2/authorization" "/login/oauth2/code")
      "sas" (list "/oauth2" "/.well-known" "/userinfo" "/connect/logout" "/login" "/signup" "/csrf" "/sessions" "/account" "/social") | toJson -}}
{{- end -}}

{{/* 주소의 호스트 (포트 빼고). HTTPRoute hostnames 용 */}}
{{- define "commerce.hostOf" -}}
{{- (split ":" (urlParse .).host)._0 -}}
{{- end -}}

{{/*
Loki·Tempo S3 저장 (ADR 0040). observability.storage.bucket 이 있을 때 loki·tempo Pod 에 같이 붙는 것.
설정 파일(files/observability/*.s3.yaml)은 이 환경변수를 -config.expand-env 로 읽는다
*/}}
{{- define "commerce.obsStorageEnv" -}}
{{- $s := .Values.observability.storage -}}
- { name: OBS_BUCKET, value: {{ $s.bucket | quote }} }
- { name: OBS_PREFIX, value: {{ $s.prefix | quote }} }
- { name: OBS_S3_ENDPOINT, value: {{ $s.endpoint | default (printf "s3.%s.amazonaws.com" $s.region) | quote }} }
- { name: OBS_S3_INSECURE, value: {{ $s.insecure | toString | quote }} }
- { name: AWS_REGION, value: {{ $s.region | quote }} }
{{- with $s.credentialsSecret }}
- name: AWS_ACCESS_KEY_ID
  valueFrom: { secretKeyRef: { name: {{ . }}, key: access-key } }
- name: AWS_SECRET_ACCESS_KEY
  valueFrom: { secretKeyRef: { name: {{ . }}, key: secret-key } }
{{- end }}
{{- end }}

{{/* 버킷이 없으면 만드는 initContainer (createBucket) 와 Pod 공통 설정. 이미지가 uid 10001 이라 PVC 를 그 그룹으로 */}}
{{- define "commerce.obsStoragePod" -}}
{{- $s := .Values.observability.storage -}}
serviceAccountName: observability-storage
securityContext:
  fsGroup: 10001
{{- if $s.createBucket }}
initContainers:
  - name: ensure-bucket
    image: {{ $s.bucketInitImage }}
    command: ["sh", "/scripts/ensure-bucket.sh"]
    env: {{- include "commerce.obsStorageEnv" . | nindent 6 }}
    volumeMounts:
      - { name: obs-scripts, mountPath: /scripts }
    resources:
      requests: { cpu: 10m, memory: 64Mi }
      limits: { memory: 256Mi }
{{- end }}
{{- end }}
