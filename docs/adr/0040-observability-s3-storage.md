# ADR 0040. 운영 환경의 Loki·Tempo 를 S3 에 저장

- 상태: 제안 (2026-12-13)
- 날짜: 2026-12-13
- 잇는 것: [ADR 0013](0013-observability.md) "남는 한계"(Tempo·Loki 로컬 디스크), [k8s 운영 정리](../k8s-operations.md) 9절

## 배경

Loki(로그)·Tempo(trace)는 모든 환경이 로컬 확인용 설정 하나를 쓴다(`infra/loki/loki.yaml`, `infra/tempo/tempo.yaml`, 차트는 그 사본).

- 저장은 컨테이너 안 `/tmp`(EKS 는 emptyDir)이고 볼륨이 없다. 이미지·설정이 바뀌어 컨테이너를 다시 만들거나 인스턴스를 바꾸면 **로그·trace 가 모두 사라진다**
- Tempo 는 24시간 보존, Loki 는 보존 기간이 없다(디스크가 찰 때까지)
- 장애 뒤 원인을 보려는 순간(재배포·재기동 직후)에 데이터가 없을 수 있다. 운영(EC2)에서는 쓸 수 없는 상태다

## 결정

### 1. 기준: 버킷이 있는 환경만 S3

환경 이름(`ec2`, `eks`)으로 나누지 않고 **관측 데이터를 둘 버킷이 있는지**로 정한다. 새 환경이 생겨도 분기가 늘지 않는다
(후속 25 의 `SCREENS_BUCKET` 과 같은 방식). S3 로 띄우는 것은 `infra/docker-compose.obs-s3.yml` 을 얹을 때뿐이다.

| 환경 | 버킷 | 저장 |
|---|---|---|
| 로컬 compose·로컬 k8s | 기본은 쓰지 않음 | 로컬 디스크 (지금 그대로). 덧붙임 파일을 얹으면 RustFS 의 `observability` |
| CI | `obs-smoke` (RustFS) | S3 설정을 RustFS 로 확인 (`scripts/smoke-obs-s3.sh`) |
| EC2 | Terraform `observability_bucket` → 사이트 설정의 `OBS_BUCKET` (예: `tfd-dev`) | **S3** (26-2). 비우면 서버 디스크 |
| EKS | 차트 `observability.storage.bucket` (예: `tfd-dev`, 접두사 `eks-`) | **S3** + WAL PVC (26-3). 비우면 emptyDir |

### 2. 버킷: 입력받은 버킷, 없으면 yml 기본값. 키는 접두사로 나눈다

버킷 이름은 `OBS_BUCKET` 으로 받고, 주지 않으면 덧붙임 파일의 기본값(`observability`, 로컬 compose 의 RustFS)을 쓴다.
주소·키도 같다(product-service 의 `PRODUCT_IMAGES_*` 와 같은 방식). 관측 전용 버킷을 새로 만들지 않고 이미 있는 버킷을 같이 쓸 수 있게,
**Loki 는 `loki/`, Tempo 는 `tempo/` 아래에만** 쓴다.

- **없으면 만든다**: Loki·Tempo 는 버킷을 만들지 않으므로 `obs-bucket-init` 이 먼저 확인한다. 404 일 때만 만들고(product-service 의 `ensureBucket` 과 같다),
  이미 있거나 확인할 권한이 없으면(403) 그대로 둔다. EC2 처럼 버킷이 이미 있는 곳에서는 아무것도 만들지 않는다
- **같이 쓰는 버킷은 접두사 단위로 막는다**(26-2)
  - 인스턴스 역할에는 `loki/*`·`tempo/*` 만 읽기·쓰기·지우기, 목록(`ListBucket`)은 그 버킷 하나에 조건 없이 준다.
    S3 는 버킷 목록 권한이 없으면 없는 객체 조회에 404 대신 403 을 내는데, 객체 조회에는 `s3:prefix` 가 없어 접두사 조건부 권한이 적용되지 않는다.
    조건을 걸면 Tempo 가 compaction 으로 사라진 메타데이터 같은 정상적인 "없음"을 권한 오류로 받는다. 대신 이 역할은 버킷의 다른 키 이름도 볼 수 있다(내용은 못 읽는다)
  - S3 수명 주기 설정은 버킷에 하나뿐이라 Terraform 이 쓰면 그 버킷에 있던 규칙을 통째로 덮는다. Terraform 이 만들지 않은 버킷에는 걸지 않는다(보존은 3 의 compactor 로 충분하다)
  - 화면 버킷(ADR 0039)을 같이 쓰게 되면 CloudFront(OAC)가 버킷 전체(`/*`)를 읽으므로, 그때는 버킷 정책의 읽기를 화면 접두사(`web/*`·`admin/*`·`auth/*`)로 좁힌다. 지금 EC2 는 화면 버킷이 아닌 버킷을 쓴다

### 3. 키·롤링·보존은 Loki·Tempo 가 맡는다

정하는 것은 버킷과 접두사뿐이다. 그 아래 키는 두 저장소가 만들고 지운다.

- **Loki**: stream 별 chunk 를 모아 차거나(기본 최대 2시간) 한가하면 압축해 `loki/fake/<stream>/…` 로 올린다. 인덱스(TSDB)는 `period: 24h` 라 하루마다 새 테이블(`loki/index/index_<일 번호>/`)이 저절로 생긴다
- **Tempo**: trace 를 WAL 에 모았다가 block 으로 잘라 `tempo/single-tenant/<block id>/` 로 올리고, compactor 가 작은 block 을 합친다
- **보존**: 두 compactor 가 지킨다. 로그 14일(`LOKI_RETENTION`, 기본 `336h`), trace 7일(`TEMPO_RETENTION`, 기본 `168h`)
- **S3 수명 주기는 안전망**: 보존 기간보다 길게(예: 30일) 둔다. 인덱스가 가리키는 chunk 를 S3 가 먼저 지우면 조회가 깨지므로 수명 주기를 주 삭제 수단으로 쓰지 않는다

### 4. 아직 안 올라간 데이터는 볼륨의 WAL 에

S3 에 올리기 전(최근 수십 분~2시간)의 데이터는 로컬 WAL 에 있다. WAL 을 볼륨(Loki `/loki`, Tempo `/var/tempo`)에 두어
컨테이너를 다시 만들어도 남고 다시 뜨면 이어서 올린다. 정상 종료할 때는 남은 것을 올린다(Loki `wal.flush_on_shutdown`).

> 2026-12-29 Tempo 3.1 로 올리면서 바뀐 것: Tempo 는 받은 trace 를 30초쯤 뒤 S3 에 올린다. 종료할 때는 올리지 않고(`flush_all_on_shutdown` 이 없어짐)
> 볼륨에 남겼다가 다시 뜨면 이어서 읽고 올린다. 보존은 compactor 대신 `backend_scheduler`·`backend_worker` 가 `TEMPO_RETENTION` 으로 지킨다.
> 2.x 가 쓴 block 은 그대로 읽지만, 3.x 에서 2.x 로 되돌리는 것은 Tempo 가 지원하지 않는다.

### 5. 설정: 도구마다 두 벌, 값은 환경변수

- 저장소 종류에 따라 설정 블록이 달라 한 파일에서 환경변수로 바꾸면 지저분해진다. 로컬 디스크용(지금 파일)과 S3 용(`loki.s3.yaml`·`tempo.s3.yaml`)을 둔다
- S3 용은 `-config.expand-env=true` 로 `OBS_BUCKET`·`OBS_PREFIX`·`OBS_S3_ENDPOINT`·`OBS_S3_INSECURE`·`AWS_REGION` 을 받는다. AWS 와 RustFS 가 같은 파일을 쓴다
  (주소 방식은 기본값 auto: AWS 주소면 virtual-host, 그 밖이면 path)
- 자격 증명: 환경변수가 있으면 그것, 없으면 EC2 인스턴스 역할(IMDS, hop limit 2 라 컨테이너에서도 받는다).
  덧붙임 파일의 키 기본값은 로컬 RustFS 개발용 값이라, EC2 는 26-2 에서 그 키를 빼(compose `!reset`) 인스턴스 역할로 가게 한다. 실제 키는 어디에도 넣지 않는다
- compose 는 `infra/docker-compose.obs-s3.yml` 을 얹으면 S3 용으로 바뀐다. Loki 는 Thanos objstore 클라이언트(`use_thanos_objstore`)라야 접두사(`storage_prefix`)를 붙일 수 있다

## 고려한 다른 안

- **관측 전용 버킷**: 권한·정책·수명 주기가 섞이지 않아 더 깔끔하다. 지금은 있는 버킷을 쓰고, 나중에 옮기려면 `OBS_BUCKET` 만 바꾸면 된다(옛 데이터는 보존 기간이 지나면 의미가 없다)
- **버킷 이름을 yml 에 고정**: 환경마다 버킷이 다르다. 기본값만 두고 입력으로 바꾼다
- **EBS 볼륨에만 저장**: 컨테이너를 다시 만들어도 남지만 인스턴스를 바꾸면 잃고, 디스크 크기를 따로 관리해야 한다
- **환경 이름으로 분기**: 환경이 늘 때마다 조건이 늘고, 버킷이 없는 환경에서 S3 설정이 켜질 수 있다
- **S3 수명 주기로만 보존**: 위 3 의 이유로 조회가 깨진다

## 남는 한계

- 메트릭(Prometheus)은 여전히 컨테이너 안(2일 보존, 볼륨 없음)이다. 오래 두려면 Thanos·Mimir 같은 다른 주제라 따로 둔다
- Loki·Tempo 는 단일 바이너리 하나라 EC2 한 대(ADR 0037 의 SPOF)와 같이 멈춘다. 그동안 들어온 로그·trace 는 Alloy 가 잠시 버퍼링하는 만큼만 남는다
- 다른 용도와 같은 버킷을 쓰면 버킷 단위 설정(수명 주기·버전 관리·암호화)을 그 용도와 나눠 가진다

## 구현 메모

- 26-1 설정과 확인: `infra/loki/loki.s3.yaml`·`infra/tempo/tempo.s3.yaml`·`infra/docker-compose.obs-s3.yml`(기본값·`obs-bucket-init`·WAL 볼륨).
  CI `infra` 의 `obs-s3` 잡이 `scripts/smoke-obs-s3.sh` 로 로컬 compose 의 RustFS 에 띄워 버킷이 없으면 만들고 다시 띄우면 그대로 쓰는지, 로그·trace 하나씩 넣고,
  정상 종료(exit 0) 뒤 `loki/`·`tempo/` 아래 chunk·인덱스·block 이 생기는지, 같은 버킷의 화면 파일 말고 다른 키가 없는지,
  WAL 볼륨까지 지우고 다시 띄워도 S3 에서 같은 로그·trace 를 찾는지 본다
- 26-2 EC2: Terraform `observability_bucket`(이미 있는 버킷 이름, 비우면 서버 디스크).
  `data "aws_s3_bucket"` 으로 있는지 보고(없으면 plan 실패) 버킷의 리전(`bucket_region`, EC2 와 다를 수 있다)으로 사이트 설정에 `OBS_BUCKET`·`OBS_S3_REGION`·`OBS_S3_ENDPOINT`·`OBS_S3_INSECURE=false` 를 넣는다.
  인스턴스 역할 정책 `s3-observability`: 객체는 `loki/*`·`tempo/*` 만 읽기·쓰기·지우기, `ListBucket` 은 그 버킷에 조건 없이(위 2. 그래서 `obs-bucket-init` 의 HeadBucket 도 200).
  `deploy.sh` 는 사이트 설정에 `OBS_BUCKET` 이 있으면 `infra/docker-compose.obs-s3.yml` + `deploy/ec2/docker-compose.ec2-obs-s3.yml`(키 기본값을 `!reset` 으로 빼 인스턴스 역할로) 을 붙인다.
  `!reset` 은 서비스마다 직접 적는다(YAML 별칭으로 묶으면 Compose v2 는 무시한다. CI 러너가 v2 라 `obs-s3` 의 EC2 조합 확인에서 드러났다).
  설정 조합은 `terraform test`(`tests/observability.tftest.hcl`, mock), compose 는 `docker compose config` 로 확인했다. 실제 AWS 에서의 권한은 apply·배포 뒤 README 의 확인 순서로 본다
- 26-3 EKS(차트): `observability.storage`(bucket·prefix·region·endpoint·insecure·credentialsSecret·serviceAccountAnnotations·createBucket·walStorage).
  bucket 이 있으면 `files/observability/*.s3.yaml`(infra 사본, CI diff)로 바꾸고, ServiceAccount `observability-storage`(IRSA annotation 또는 Pod Identity 연결),
  WAL PVC `loki-wal`·`tempo-wal`(Deployment 는 이미 Recreate, PVC 권한은 `fsGroup: 10001`), createBucket 이면 initContainer 가 `infra/obs-s3/ensure-bucket.sh`(compose 와 같은 파일)로 버킷을 만든다.
  **환경 여럿이 한 버킷을 쓰면 접두사를 나눈다**(`OBS_PREFIX`, 예: `eks-` → `eks-loki/`·`eks-tempo/`): 두 Loki 가 같은 인덱스에 쓰고 compactor 가 서로의 데이터를 지운다.
  Loki 는 접두사에 영문·숫자·대시만 받는다(`eks/` 는 기동 때 설정 오류).
  CI kind 는 차트 안 RustFS 로 S3 모드를 켜고 시나리오 11 뒤 loki·tempo 를 다시 띄워 버킷에 chunk·인덱스·block 이 생기는지 본다(기본 emptyDir 은 argocd 잡)
