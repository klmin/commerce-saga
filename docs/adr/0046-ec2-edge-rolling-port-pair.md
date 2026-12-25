# ADR 0046. EC2 배포 때 Gateway·auth-service 를 끊지 않는다: 호스트 포트 두 개를 ALB 에 미리 등록해 두고 번갈아 쓴다

- 상태: 채택 (2026-12-24, 사용자가 B 안을 고름). 46-1~46-3 구현·배포함. auth-service·gateway 모두 배포 때 끊김 0건을 확인했다
- 날짜: 2026-12-24
- 대체(46-3 적용, 2026-12-24): [ADR 0042](0042-ec2-edge-single-cloudfront-no-caddy.md) 4절 "Gateway·auth-service 는 다시 만들고"
- 잇는 것: [PROGRESS 4-9절](../PROGRESS.md) "EC2 콘솔 적용 현황"

## 배경

```
브라우저 → CloudFront → ALB ─┬→ EC2 :8000 gateway       (호스트 포트 하나 = 컨테이너 하나)
                            └→ EC2 :8086 auth-service
```

ALB 가 호스트 포트로 바로 붙어 새 컨테이너를 옛 것과 같이 띄울 수 없다. 그래서 `deploy.sh` 는 둘을 멈추고 다시 만든다.
ADR 0042 는 이 끊김(약 1분)을 받아들였다. 2026-12-23(UTC) 배포 로그에서 잰 값이다. ALB 쪽 10초는 헬스체크 설정으로 계산한 값이다.

| | 다시 만드는 시간 (멈춤 → healthy) | ALB 가 다시 받기까지 (5초 × 2번) | 끊김 |
|---|---|---|---|
| auth-service (배포 8번) | 27~29초 | 약 10초 | 약 40초: 로그인·가입·토큰 갱신 |
| gateway (배포 4번) | 24~25초 | 약 10초 | 약 35초: `/api/*` 전부 |

- 둘은 따로 끊긴다. 백엔드가 모두 바뀐 배포에서는 약 4분 간격으로 두 번이다
- 둘 중 하나라도 바뀐 배포에서만 끊긴다. 하지만 `libs/`·`build-logic/`·Gradle 설정이 바뀌면 모든 이미지가 새로 만들어져 늘 해당한다.
  배포가 잦은 날은 여러 번이고(2026-12-23 에 auth-service 만 8번), 사이트를 확인하던 중에 실제로 502 를 봤다
- 주문 Saga 는 Kafka 로 이어지므로 데이터가 틀어지지는 않는다. 문제는 그 시간의 화면 오류뿐이다

## 결정 (B 안)

### 1. 서비스마다 호스트 포트 두 개, ALB 대상도 둘을 늘 등록해 둔다

```
대상 그룹 gateway      : EC2 :8000 (healthy)   EC2 :8001 (비어 있음, unhealthy)
대상 그룹 auth-service : EC2 :8086 (healthy)   EC2 :8087 (비어 있음, unhealthy)
```

- compose 의 호스트 포트를 범위로 연다(`"8000-8001:8000"`, `"8086-8087:8086"`). 컨테이너가 둘이면 Docker 가 남는 쪽을 준다
- ALB 는 헬스체크로 살아 있는 쪽에만 보낸다. **배포가 AWS API 를 부르지 않는다**(등록·해제 없음).
  ADR 0037·0042 가 "ALB 로 롤링"을 버린 이유가 포트를 번갈아 등록·해제하는 것이었는데, 둘 다 등록해 두면 그 일이 없다
- `deploy.sh` 는 안쪽 서비스에 쓰는 `rollout`(하나 더 띄우고 옛 것 내리기)을 쓴다. 두 서비스는 healthy 뒤 15초 대기와
  더 긴 종료 유예(`docker stop -t 60`)를 더한다(2절). `recreate` 는 없앤다

### 2. 옛 컨테이너는 ALB 가 뺀 뒤에 닫는다

바로 멈추면 ALB 가 알아차리기까지(5초 × 2번) 요청이 닫힌 포트로 가 502 가 된다. 순서를 이렇게 둔다.

1. 새 컨테이너가 healthy → ALB 헬스체크가 새 포트에 실제로 오는지 확인 → 15초 기다린다(ALB 가 새 포트를 healthy 로 본다).
   60초 안에 오지 않으면(대상 등록·보안 그룹 누락) 새 컨테이너를 지우고 배포를 멈춘다. 옛 것이 계속 받는다
2. 옛 컨테이너에 SIGTERM → 앱이 readiness 를 내리고(`REFUSING_TRAFFIC`) 15초 동안 요청은 계속 받는다 → ALB 가 뺀다 → graceful shutdown

- 앱이 기다리는 시간은 설정으로 두고 기본은 0 이다. EKS 는 `preStop` 5초가 같은 일을 하므로 바꾸지 않는다
- ALB 헬스체크 경로를 `/actuator/health/readiness` 로 바꾼다. **대상을 둘로 늘리기 전에 바꿔야 한다.** 지금 경로(`/actuator/health`)도
  종료할 때 503 이 되지만 Redis 가 멈춰도 503 이다. 그러면 두 대상이 모두 unhealthy 라 ALB 가 비어 있는 포트로도 보내(fail-open)
  요청 절반이 502 가 된다(지금은 대상이 하나라 앱이 받아 503 으로 답한다). readiness 는 Redis·DB 를 보지 않는다(46-1 테스트)
- 종료 유예는 40초 → 60초(대기 15초 + graceful shutdown 최대 30초보다 길게). `deploy.sh` 의 `docker stop -t` 가 compose 의
  `stop_grace_period` 보다 우선하므로 둘 다 바꾼다

### 3. 두 버전이 잠깐 같이 돈다

약 1분 동안 옛 버전과 새 버전이 함께 요청을 받는다. EKS 는 이미 이렇게 배포하므로 새 제약은 아니지만 EC2 에서도 지켜야 한다.

- auth-service 의 Flyway 변경은 옛 버전이 도는 채로 적용된다. 열·테이블 삭제는 쓰지 않게 바꾼 release 다음에 한다
- Redis 세션(Gateway·SSO)은 두 버전이 서로 읽을 수 있어야 한다
- 서명 키와 Gateway 클라이언트 키는 볼륨을 같이 쓴다([ADR 0033](0033-gateway-private-key-jwt.md))

## 고려한 다른 안

| 안 | 끊김 | 바꿀 것 | 판단 |
|---|---|---|---|
| **A. 그대로 둔다** | 서비스마다 약 35~40초 | 없음 | 시연용 한 대라면 이것도 맞다. 배포가 드물면 A 로 충분 |
| **B. 포트 두 개를 미리 등록 (채택)** | 정상 배포에서는 없음(목표) | compose·`deploy.sh`·종료 대기 코드, AWS 는 한 번(대상 2개·보안 그룹 포트 2개·헬스체크 경로) | 새 부품이 없고 배포가 AWS API 에 묶이지 않는다 |
| C. 배포 때 대상 등록·해제 | 없음 | `deploy.sh` 가 AWS API 호출, EC2 역할에 권한 추가 | B 와 결과가 같은데 권한과 실패 경우가 는다 |
| D. Caddy 를 다시 앞에 | 없음(Caddy 자신이 바뀔 때는 끊김) | ALB 대상·헤더 정리·믿는 프록시를 되돌림 | ADR 0042 를 뒤집는다. 헤더 정리가 두 곳이 된다 |
| E. 시작을 빠르게(JDK AOT 캐시), 헬스체크 간격 줄이기 | 줄지만 남음 | 이미지 빌드에 훈련 실행 추가 | 끊김이 남는다. B 뒤에 따로 해도 된다 |
| F. EC2 두 대 + 인스턴스 단위 롤링 | 없음 | DB·Kafka·Redis 를 밖으로, 서버 비용 두 배(월 약 $120 추가) | 그 자리는 EKS 다(PROGRESS 4-8절) |

## 남는 한계

- 새 컨테이너가 뜨는 동안 메모리를 최대 768MB 더 쓴다. 안쪽 서비스 롤링과 같은 양이고 한 번에 하나씩이다
- 대상 그룹마다 하나는 늘 unhealthy 로 보인다. `UnHealthyHostCount` 로 경보를 걸면 안 되고 `HealthyHostCount < 1` 을 써야 한다
- 두 대상이 모두 unhealthy 면 ALB 는 둘 다에 보낸다(fail-open). 비어 있는 포트로 간 요청은 502 다. readiness 경로를 쓰면 readiness 에 답하는 앱이 하나도 없을 때뿐이다
- 옛 컨테이너가 기다리는 15초 동안 처리한 요청은 trace·로그가 Tempo·Loki 에 남지 않을 수 있다. OpenTelemetry agent 가 SIGTERM 을 받으면
  바로 수집을 끝낸다. 그래서 끊김은 바깥에서 부른 응답으로 잰다
- Redis·Postgres 같은 인프라 컨테이너가 바뀌는 배포는 여전히 끊긴다
- EC2 를 다시 시작하거나 한 대가 고장 나면 끊긴다

## 구현 메모

이 순서로 한다. 46-2 의 AWS 변경은 46-3 머지 **전에** 해도 지금 배포에 영향이 없다(빈 포트가 unhealthy 로 하나 더 보일 뿐이다).

| 단계 | 내용 |
|---|---|
| 46-1 | 종료 대기(`TrafficDrain`, `SHUTDOWN_DRAIN_WAIT` 기본 0): readiness 는 Boot 가 먼저 내리고 앱은 기다린 뒤 graceful shutdown. 두 서비스 테스트: 기다리는 동안 요청은 200·readiness 는 503 |
| 46-2 | (사용자, 콘솔) 이 순서로: 헬스체크 경로 → 보안 그룹 8001·8087(ALB 나감, EC2 들어옴) → 대상 그룹에 같은 인스턴스를 8001·8087 로 하나씩 더 등록. 저장소 Terraform 도 같게 |
| 46-3 | compose 포트 범위·`SHUTDOWN_DRAIN_WAIT=15s`·`stop_grace_period`, `deploy.sh` 에서 `recreate` → `rollout`(healthy 뒤 15초 대기, `docker stop -t 60`). 배포하는 동안 1초마다 `/api/me`·`/csrf` 를 불러 5xx 가 없는지 재고 시나리오로 남김 |

- 2026-12-24 확인(로컬 Docker Compose 5.7.1, 작은 웹 서버): `ports: "18000-18001:80"` 에 `--no-recreate --scale 2` 를 하면 새 컨테이너가 빈 포트를 받고,
  옛 것을 지운 뒤 다음 배포는 반대 포트로 간다
- 2026-12-24 확인(로컬, 실제 Gateway 이미지 + ALB 를 흉내 낸 프로그램, 헬스체크 5초 × 2번·대기 15초): 지금의 고정 포트에서 범위로 넘어가는
  첫 배포와 그다음 배포 동안 요청 3,277건 중 실패 0건. 같은 확인을 시간을 줄여 CI 에서 돌린다(`deploy/ec2/tests/rollout-test.sh`)
- 2026-12-24 46-3 첫 배포(실제 ALB, [시나리오 35](../scenarios/35-ec2-edge-rolling.md)): 새 포트에 ALB 헬스체크가 왔고 배포가 성공했다.
  1초마다 부른 요청 중 auth-service 는 8초 구간에서 5건, gateway 는 10초 구간에서 5건이 502 였다. 이 배포에서만 옛 컨테이너에 대기 설정(`SHUTDOWN_DRAIN_WAIT`)이 없어
  예상한 끊김이다. 대기 설정이 있는 컨테이너를 바꾸는 다음 배포에서 0건인지 잰다
- 2026-12-24 그다음 배포(PR #332, [시나리오 35](../scenarios/35-ec2-edge-rolling.md) 35b): auth-service 만 롤링됐고, 1초마다 부른 `/csrf` 가 롤링 1분 동안 60건 모두 200 이었다.
  gateway 는 바뀌지 않아 재지 못했다
- 2026-12-24 그 뒤 배포 네 번([시나리오 35](../scenarios/35-ec2-edge-rolling.md) 35c): auth-service 네 번, gateway 두 번 롤링됐고 모두 끊김 0건이다
