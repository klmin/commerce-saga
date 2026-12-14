# ADR 0041. EKS 의 수집기 Alloy 를 두 개로 (clustering + trace id 로 나누기)

- 상태: 제안 (2026-12-13)
- 날짜: 2026-12-13
- 잇는 것: [ADR 0013](0013-observability.md) "Alloy 가 단일 장애점(SPOF)이 되는 문제", [k8s 운영 정리](../k8s-operations.md) 9절

## 배경

trace·로그·메트릭을 모두 Alloy 하나가 모은다(ADR 0013 "메트릭도 Alloy 로"). Alloy 가 멈추면 세 가지가 같이 빈다.

- 지금은 `MetricsPipelineDown`(`up{job="alloy"}` 가 1분 없음)으로 **끊긴 것을 알리는 데까지**다. 그동안 다른 경보는 판단할 데이터가 없다(`ServiceDown` 도 울리지 않는다)
- EKS 에서 Alloy Pod 가 바뀌는 일은 드물지 않다: 설정을 바꿀 때마다(체크섬 annotation) 롤링, 노드 교체·축소, OOMKilled(limit 512Mi, tail sampling 이 trace 를 들고 있음). 그때마다 수 초~수십 초 수집이 빈다
- 서비스 안의 OpenTelemetry agent 는 보내기 실패를 몇 번 다시 보내고 큐(span·로그 각 2,048개)에 잠시 들고 있다. 그보다 길면 버린다. 메트릭은 pull 이라 그동안 긁은 것이 없다

replicas 만 늘리면 안 되는 이유는 ADR 0013 에 적었다. 메트릭은 같은 대상을 겹쳐 긁고, tail sampling 은 한 trace 의 span 이 Alloy 둘로 나뉘어 각자 반쪽으로 판단한다.

## 결정

### 1. 범위: EKS 만 두 개. compose·EC2 는 하나 그대로, 설정 파일은 하나

| 환경 | Alloy | 이유 |
|---|---|---|
| 로컬 compose·CI | 1 | 확인용 |
| EC2 | 1 (`restart: unless-stopped` 그대로) | 서버가 한 대라 Alloy 를 늘려도 서버와 같이 멈춘다. 늘리는 값이 없다 |
| 로컬 k8s(kind) | 1 (차트 기본값) | 자원 |
| EKS | **2** (`values-eks.yaml`) | Pod 가 바뀌어도 남은 쪽이 받는다 |

`config.alloy` 는 지금처럼 compose·차트가 같이 쓴다(CI 사본 `diff`). 아래 2·3 은 Alloy 가 하나여도 그대로 돈다(로컬에서 확인).
개수만 차트 값(`observability.alloy.replicas`)으로 바꾼다.

### 2. 메트릭: clustering 으로 대상을 나눠 긁는다

- 차트가 `--cluster.enabled=true --cluster.join-addresses=alloy-cluster:12345` 로 띄운다. `alloy-cluster` 는 Pod 주소를 그대로 주는 헤드리스 Service
- 수집(`prometheus.scrape`)마다 `clustering { enabled = true }`. 대상을 해시로 나눠 **한 대상은 한 Alloy 만** 긁고, 하나가 빠지면 남은 쪽이 넘겨받는다
- compose 는 `--cluster.enabled` 를 주지 않는다. 그러면 `clustering` 블록은 아무 일도 하지 않고 혼자 다 긁는다
- **Alloy 자기 지표(`job="alloy"`)만 나누지 않는다.** 각자 자기를 긁는다(`instance` = Pod 이름). 나누면 주소가 같은 대상 하나로 보여 한 Alloy 의 지표만 남는다
- k8s 만 있는 노드 컨테이너 지표(`kubernetes.alloy`, 노드마다 대상 하나)도 나눠 긁는다

### 3. trace: 받은 Alloy 가 trace id 로 다시 나눠 보낸다 (같은 Deployment 안에서 2단)

```
서비스 ──OTLP──▶ Service alloy (아무 Pod) ─┬─ 로그 ──▶ batch ──▶ Loki
                                         └─ trace ──▶ loadbalancing(trace id) ──▶ alloy-cluster:4319 (정해진 Pod)
                                                                                    └─▶ tail sampling ──▶ batch ──▶ Tempo
```

- 받는 쪽(4317·4318)은 상태가 없어 아무 Pod 가 받아도 된다. trace 는 `otelcol.exporter.loadbalancing` 이 **trace id 로 Pod 하나를 정해** 그 Pod 의 내부 포트(4319, OTLP gRPC)로 보내고, 거기서 tail sampling 한다
- 보낼 곳은 DNS 로 찾는다(`ALLOY_PEERS`: k8s `alloy-cluster`, compose `alloy`). Kubernetes API 권한이 늘지 않고, compose 에서도 같은 설정이 자기 자신으로 보낸다
- 로그는 상태가 없어 받은 Pod 에서 바로 Loki 로 보낸다
- 수집용 Deployment 와 tail sampling 용 StatefulSet 을 따로 두는 2단 구성은 쓰지 않는다(아래 "고려한 다른 안")

### 4. Pod 가 바뀔 때: 둘이 같이 빠지지 않게

- `PodDisruptionBudget` `maxUnavailable: 1`(replicas 가 2 이상일 때만), 롤링 `maxUnavailable: 0`·`maxSurge: 1`
- 노드를 나눠 둔다(`topologySpreadConstraints`, 노드 기준, 못 맞추면 그대로 띄움). 노드 하나가 빠질 때 둘이 같이 빠지지 않게
- 메모리 limit 은 Pod 마다 512Mi 그대로(trace 를 나눠 들어 Pod 당 부담은 줄어든다)

### 5. 경보: 모두 멈춤 + 하나 빠짐

- `MetricsPipelineDown` 은 그대로다(Alloy 가 **모두** 멈춰 `up{job="alloy"}` 가 하나도 없음)
- 새 경보 `CollectorPeerMissing`: 클러스터에 참여한 Alloy 수(`cluster_node_peers{state="participant"}`)가 기대 개수보다 적은 채 5분.
  기대 개수는 경보 문턱값 `ALERT_COLLECTOR_PEERS`(프로필 기본 1)이고, 차트가 `observability.alloy.replicas` 를 넘긴다(PR #251 의 덮어쓰기 환경 변수).
  clustering 을 끈 compose·EC2 에는 그 지표가 없어 울리지 않는다. 롤링(수십 초)은 5분 안에 끝나 울리지 않는다

## 고려한 다른 안

- **수집 Deployment + tail sampling StatefulSet 2단**(OpenTelemetry 문서의 기본형): 역할이 나뉘어 각자 늘릴 수 있지만, 매니페스트·설정 파일이 둘이 되고 compose 와 같은 파일을 쓸 수 없다. 지금 규모(Pod 둘)에서는 같은 Pod 안의 2단으로 충분하다. 받는 양이 tail sampling 보다 훨씬 많아지면 나눈다
- **DaemonSet(노드마다 Alloy)**: 노드 로그 파일·kubelet 수집에 맞는 모양이다. 지금은 서비스가 OTLP 로 보내 파일을 읽지 않고, 노드가 늘면 tail sampling 이 노드마다 나뉜다
- **Kubernetes resolver**(`loadbalancing` 의 `kubernetes { service = ... }`): Endpoints 변화를 바로 알지만 Alloy 에 Endpoints 읽기 권한이 늘고 compose 에서 못 쓴다. DNS 는 5초마다 다시 찾는다
- **replicas 만 늘리기**: 메트릭 중복·tail sampling 반쪽 판단(ADR 0013)
- **관리형 수집(ADOT·CloudWatch Agent 등)**: 설정이 compose 와 갈라지고 tail sampling 정책을 옮겨야 한다

## 남는 한계

- Pod 가 빠지면 그 Pod 가 판단을 기다리며 들고 있던 trace(`decision_wait` 10초어치)는 잃는다. 같은 때에 trace id → Pod 배정이 바뀌어 한 trace 가 두 Pod 에서 반씩 판단될 수 있다(오류 span 이 없는 쪽 반이 비율로 버려질 수 있다). 그 사이 로그·메트릭은 남은 Pod 가 받는다
- DNS 로 Pod 목록을 5초마다 다시 찾는다. 빠진 Pod 로 보낸 trace 는 다시 찾을 때까지 실패한다(재시도 뒤 버림)
- EC2·compose 는 Alloy 하나 그대로다. EC2 는 서버 자체가 하나라 Alloy 만 늘려서는 나아지지 않는다
- 클러스터 밖에서의 확인(수집이 통째로 멈춘 것을 Alertmanager 도 멈춘 상태에서 알기, dead man's switch)은 이 ADR 범위 밖이다(k8s 운영 정리 9절)

## 구현 메모

- 로컬 확인(2026-12-13, `grafana/alloy:v1.22.0` 두 개를 compose 로, 헤드리스 대신 같은 네트워크 별칭):
  - 같은 trace id 의 span 20쌍을 두 Alloy 에 하나씩 보냈더니 tail sampling 이 받은 새 trace 는 10 + 10 = 20(나누지 않으면 40)
  - 수집 대상 4개가 3 + 1 로 나뉘고 `up` 은 대상마다 하나, Alloy 자기 지표는 `instance` 가 달라 둘 다 남음
  - 하나를 멈추자 남은 쪽이 `cluster_node_peers` 1 로 대상 4개를 모두 긁고, 이어 보낸 trace 20개를 오류 없이 자기에게 보냄
  - `--cluster.enabled` 없이 같은 설정을 하나로 띄우면 대상을 모두 긁고 trace 도 자기에게 보냄(`cluster_node_peers` 지표 없음)
- 27-1 에서 한 PR 로 구현: `config.alloy`(compose·차트 사본), 차트(`observability.alloy.replicas`·헤드리스 Service `alloy-cluster`·PDB·노드 분산·롤링 `maxUnavailable: 0`·cluster 인자·`ALLOY_PEERS`), compose `ALLOY_PEERS: alloy`, 경보 `CollectorPeerMissing`·프로필 `ALERT_COLLECTOR_PEERS=1`(차트는 replicas 를 넘기고, `alerts.overrides` 에 있으면 그 값), `values-eks.yaml` replicas 2
- 구현한 `config.alloy` 그대로 다시 확인(Alloy 두 개 + Tempo·Loki·Prometheus): trace 20개가 12 + 8 로 나뉨, `up` 은 대상마다 하나, Prometheus 에서 `min(cluster_node_peers{job="alloy", state="participant"})` 2 → 하나를 멈추면 1(경보식 참), 로그가 Loki 에 들어감. compose 의 Alloy 하나로도 trace 가 자기에게 가서 tail sampling 됨
- 헤드리스 Service 는 `publishNotReadyAddresses: true`: 첫 CI 에서 처음 뜬 Alloy 가 자기 주소를 찾기 전에 받은 trace 를 보낼 곳이 없어 503(`couldn't find the exporter`)으로 답했다(agent 가 다시 보냄)
- CI `k8s / kind` 는 Alloy 를 2개로 띄운다: 시나리오 11(trace·로그)이 나눠 보내는 길을 지나고, "수집기 두 개" 단계가 참여 수 2, 두 Pod 의 서비스 수집 주소가 겹치지 않고 합이 `up{job="services"}` 시계열 수와 같음, `CollectorPeerMissing` 이 없음을 본다
