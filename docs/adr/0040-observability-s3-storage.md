# ADR 0040. 운영 환경의 Loki·Tempo 를 S3 에 저장

- 상태: 제안 (2026-12-13)
- 날짜: 2026-12-13
- 잇는 것: [ADR 0013](0013-observability.md) "남는 한계"(Tempo·Loki 로컬 디스크), [k8s 운영 정리](../k8s-operations.md) 9절, [ADR 0039](0039-ec2-screens-cloudfront-s3.md) 화면 버킷

## 배경

Loki(로그)·Tempo(trace)는 모든 환경이 로컬 확인용 설정 하나를 쓴다(`infra/loki/loki.yaml`, `infra/tempo/tempo.yaml`, 차트는 그 사본).

- 저장은 컨테이너 안 `/tmp`(EKS 는 emptyDir)이고 볼륨이 없다. 이미지·설정이 바뀌어 컨테이너를 다시 만들거나 인스턴스를 바꾸면 **로그·trace 가 모두 사라진다**
- Tempo 는 24시간 보존, Loki 는 보존 기간이 없다(디스크가 찰 때까지)
- 장애 뒤 원인을 보려는 순간(재배포·재기동 직후)에 데이터가 없을 수 있다. 운영(EC2)에서는 쓸 수 없는 상태다

## 결정

### 1. 기준: 버킷이 있는 환경만 S3

환경 이름(`ec2`, `eks`)으로 나누지 않고 **관측 데이터를 둘 버킷이 있는지**로 정한다. 새 환경이 생겨도 분기가 늘지 않고,
"운영할 만한 환경인가"는 버킷을 만드는 인프라 코드 한 곳에서 정해진다(후속 25 의 `SCREENS_BUCKET` 과 같은 방식).

| 환경 | 버킷 | 저장 |
|---|---|---|
| 로컬 compose·로컬 k8s | 없음 | 로컬 디스크 (지금 그대로) |
| CI | RustFS 버킷 | S3 설정을 RustFS 로 확인 (`scripts/smoke-obs-s3.sh`) |
| EC2 | 화면 버킷 (아래 2) | **S3** |
| EKS | 따로 결정 (26-3) | 지금 그대로 |

### 2. 버킷: 화면 버킷을 같이 쓰고 키 접두사로 나눈다

새 버킷은 만들지 않는다(사용자 결정 2026-12-13). ADR 0039 의 화면 버킷을 같이 쓰고 **Loki 는 `loki/`, Tempo 는 `tempo/` 아래에만** 쓴다.
같이 쓰면 생기는 위험은 접두사 단위로 막는다(26-2).

| 위험 | 막는 법 |
|---|---|
| CloudFront(OAC)가 버킷 전체(`/*`)를 읽는다. 원본 경로 설정 하나가 잘못되면 로그가 CDN 으로 나갈 수 있다 | 버킷 정책의 CloudFront 읽기를 화면 접두사(`web/*`·`admin/*`·`auth/*`)로 좁힌다 |
| 화면 쪽은 배포 역할에 쓰기만(지우기 없음), 관측 쪽은 지우기까지 필요하다 | 인스턴스 역할에 `loki/*`·`tempo/*` 만 읽기·쓰기·지우기, 목록은 같은 접두사 조건으로 |
| 화면은 옛 자산을 남기고 관측 데이터는 지운다 | 수명 주기 규칙은 `loki/`·`tempo/` 접두사 필터로만 |
| 화면 버킷은 CloudFront 를 쓸 때만 있다(`local.cdn`) | 기준(1)대로 버킷이 없으면 로컬 디스크다. 버킷은 `force_destroy` 가 없어 CDN 을 꺼도 비어 있지 않으면 Terraform 이 지우지 못한다 |

화면 업로드(`upload-screens.sh`)는 화면 접두사 아래만 쓰고 지우지 않으므로 `loki/`·`tempo/` 를 건드리지 않는다.

### 3. 키·롤링·보존은 Loki·Tempo 가 맡는다

정하는 것은 버킷과 접두사뿐이다. 그 아래 키는 두 저장소가 만들고 지운다.

- **Loki**: stream 별 chunk 를 모아 차거나(기본 최대 2시간) 한가하면 압축해 `loki/fake/<stream>/…` 로 올린다. 인덱스(TSDB)는 `period: 24h` 라 하루마다 새 테이블(`loki/index/index_<일 번호>/`)이 저절로 생긴다
- **Tempo**: trace 를 WAL 에 모았다가 block 으로 잘라 `tempo/single-tenant/<block id>/` 로 올리고, compactor 가 작은 block 을 합친다
- **보존**: 두 compactor 가 지킨다. 로그 14일(`LOKI_RETENTION`, 기본 `336h`), trace 7일(`TEMPO_RETENTION`, 기본 `168h`)
- **S3 수명 주기는 안전망**: 보존 기간보다 길게(예: 30일) 둔다. 인덱스가 가리키는 chunk 를 S3 가 먼저 지우면 조회가 깨지므로 수명 주기를 주 삭제 수단으로 쓰지 않는다

### 4. 아직 안 올라간 데이터는 볼륨의 WAL 에

S3 에 올리기 전(최근 수십 분~2시간)의 데이터는 로컬 WAL 에 있다. WAL 을 볼륨(Loki `/loki`, Tempo `/var/tempo`)에 두어
컨테이너를 다시 만들어도 남고 다시 뜨면 이어서 올린다. 정상 종료할 때는 남은 것을 올린다(Loki `wal.flush_on_shutdown`, Tempo `flush_all_on_shutdown`).

### 5. 설정: 도구마다 두 벌, 값은 환경변수

- 저장소 종류에 따라 설정 블록이 달라 한 파일에서 환경변수로 바꾸면 지저분해진다. 로컬 디스크용(지금 파일)과 S3 용(`loki.s3.yaml`·`tempo.s3.yaml`)을 둔다
- S3 용은 `-config.expand-env=true` 로 `OBS_BUCKET`·`OBS_S3_ENDPOINT`·`OBS_S3_INSECURE`·`AWS_REGION` 을 받는다. AWS 와 RustFS 가 같은 파일을 쓴다
  (주소 방식은 기본값 auto: AWS 주소면 virtual-host, 그 밖이면 path)
- 자격 증명: 환경변수가 있으면 그것(CI 의 RustFS 키), 없으면 EC2 인스턴스 역할(IMDS, hop limit 2 라 컨테이너에서도 받는다). 키를 설정에 넣지 않는다
- compose 는 `infra/docker-compose.obs-s3.yml` 을 얹으면 S3 용으로 바뀐다. Loki 는 Thanos objstore 클라이언트(`use_thanos_objstore`)라야 접두사(`storage_prefix`)를 붙일 수 있다

## 고려한 다른 안

- **관측 전용 버킷**: 권한·정책·수명 주기가 섞이지 않아 더 깔끔하다. 새 버킷을 만들 수 없어 접어 두었고, 나중에 옮기려면 `OBS_BUCKET` 만 바꾸면 된다(옛 데이터는 보존 기간이 지나면 의미가 없다)
- **EBS 볼륨에만 저장**: 컨테이너를 다시 만들어도 남지만 인스턴스를 바꾸면 잃고, 디스크 크기를 따로 관리해야 한다
- **환경 이름으로 분기**: 환경이 늘 때마다 조건이 늘고, 버킷이 없는 환경에서 S3 설정이 켜질 수 있다
- **S3 수명 주기로만 보존**: 위 3 의 이유로 조회가 깨진다

## 남는 한계

- 메트릭(Prometheus)은 여전히 컨테이너 안(2일 보존, 볼륨 없음)이다. 오래 두려면 Thanos·Mimir 같은 다른 주제라 따로 둔다
- Loki·Tempo 는 단일 바이너리 하나라 EC2 한 대(ADR 0037 의 SPOF)와 같이 멈춘다. 그동안 들어온 로그·trace 는 Alloy 가 잠시 버퍼링하는 만큼만 남는다
- 관측 데이터가 화면 버킷(CloudFront 를 쓸 때만 있음)에 묶인다

## 구현 메모

- 26-1 설정과 확인: `infra/loki/loki.s3.yaml`·`infra/tempo/tempo.s3.yaml`·`infra/docker-compose.obs-s3.yml`.
  CI `infra` 의 `obs-s3` 잡이 `scripts/smoke-obs-s3.sh` 로 로컬 compose 의 RustFS 에 띄워 로그·trace 하나씩 넣고,
  정상 종료(exit 0) 뒤 `loki/`·`tempo/` 아래 chunk·인덱스·block 이 생기는지, 같은 버킷의 화면 파일 말고 다른 키가 없는지,
  WAL 볼륨까지 지우고 다시 띄워도 S3 에서 같은 로그·trace 를 찾는지 본다
