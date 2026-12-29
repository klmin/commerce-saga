# ADR 0065. EKS 비밀값은 파라미터 스토어에 두고 External Secrets 로 가져온다

- 상태: 채택 (2026-12-30 사용자 결정)
- 날짜: 2026-12-30
- 잇는 것: [ADR 0014](0014-k8s-deployment.md)(k8s 배포, 서명 키 Secret), [ADR 0033](0033-gateway-private-key-jwt.md)(Gateway 클라이언트 키)

## 배경

EKS 도 DB 비밀번호로 저장소에 공개된 로컬 개발용 값을 썼다. 서명 키는 클러스터 안 Job 이 만들어 클러스터를 지우면 사라졌다. 구글·카카오·토스 비밀 키도 곧 필요한데, 손으로 만든 Secret 은 클러스터를 새로 만들 때마다 다시 넣어야 한다.

## 결정

- **비밀값은 AWS 파라미터 스토어**(표준 등급 SecureString, `/orderly/eks/` 아래), **일반 설정은 지금처럼 Git 의 values** 에 둔다
- **External Secrets Operator(ESO)가 읽어 지금과 같은 이름의 Secret 을 만든다**(`externalSecrets.enabled`, `templates/external-secrets.yaml`). 읽는 쪽은 그대로라 자바 코드가 바뀌지 않는다. 로컬·kind·compose 는 끈 채로 개발용 값을 쓴다
- **DB 계정은 처음부터 그 비밀번호로 만든다.** 초기화 SQL(`infra/postgres/init` 의 사본)에는 개발용 비밀번호가 적혀 있다. 그 앞에 `00-service-roles.sql` 을 돌려 계정을 먼저 만들면 원래 SQL 은 있는 계정을 건너뛴다. 사본이 같다는 CI 검사도 그대로다. `postgres` 계정은 이미지가 빈 볼륨에서만 비밀번호를 정하므로, 컨테이너가 뜰 때마다(`postStart`) Secret 값으로 맞춘다
- **`kid` 는 키의 해시로 정한다.** 따로 저장하면 키만 바꾸고 `kid` 를 그대로 두는 실수가 생긴다
- **권한은 최소로**: ESO 는 Pod Identity 로 `ssm:GetParameter` 를 그 경로에만 갖는다. 클러스터 안에서도 `commerce` namespace 의 Secret 만 다루고(`scopedRBAC`), AWS 로 쓰기와 ServiceAccount 토큰 발급은 끈다
- **순서**: ESO(앱 wave -2) → SecretStore(-2) → ExternalSecret(-1) → 나머지(0). 값이 없으면 ExternalSecret 이 Degraded 가 되고 sync 가 거기서 실패해 다시 시도한다. CRD 가 아직 없을 때도 같은 재시도로 넘어간다. `scripts/eks-argocd.sh` 는 그 전에 Pod Identity 연결과 파라미터 이름을 확인하고 없으면 멈춘다
- **값은 처음 한 번 `scripts/eks-secrets.ps1` 이 넣는다.** 만들 이름을 차트에서 읽어 목록이 한 곳에만 있다. 이미 있는 값은 덮어쓰지 않는다

## 고르지 않은 것

- Secrets Manager: 비밀값 하나에 월 요금이 있다. 자동 교체가 필요해지면 SecretStore 의 `service` 만 바꾼다
- Sealed Secrets(암호화해 Git 에): 클러스터를 지우면 푸는 키도 따로 지켜야 한다
- Secrets Store CSI 드라이버: Pod 가 볼륨을 마운트해야 Secret 이 생겨 Strimzi Connect·Job 까지 볼륨을 붙여야 한다
- ESO 의 검증 웹훅과 인증서 컨트롤러: Pod 두 개가 늘고, 웹훅이 뜨기 전의 sync 가 거절된다. 정의는 우리 차트에서만 나오고 CI 가 본다

## 감수한 것

- 파라미터를 바꿔도 Pod 는 다시 띄워야 새 값을 읽는다. DB 비밀번호는 초기화 Job(sync 마다)이 먼저 DB 에 넣어야 한다 (순서는 [deploy/README.md](../../deploy/README.md) "EKS 비밀값")
- ESO 는 최신 minor 만 지원한다. 차트 버전을 고정하므로(3.0.0) 가끔 올려야 한다
