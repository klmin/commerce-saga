# Orderly (commerce-saga)

**[app.klmin.dev](https://app.klmin.dev)** 에서 돌고 있는 쇼핑몰 데모. 쇼핑몰 이름은 Orderly, 프로젝트(저장소) 이름은 commerce-saga 다. 상품은 예시이고 결제는 테스트라 돈이 나가지 않는다.

주문 한 건이 재고·쿠폰·포인트·결제 서비스를 지나간다. 서비스마다 DB 가 따로라 한 트랜잭션으로 묶을 수 없다. 이때 생기는 **분산 정합성 문제를 실제로 재현하고, 해결하고, 숫자로 확인한** 프로젝트다.

| 상품 목록 | 상품 상세 |
|---|---|
| ![상품 목록 화면](docs/images/home.jpg) | ![상품 상세 화면](docs/images/product.jpg) |

## 해결한 문제

| 문제 | 해결 | 확인한 결과 |
|---|---|---|
| 결제가 실패했는데 재고·포인트는 이미 빠졌다 | **Saga 오케스트레이션**, 실패하면 역순으로 되돌림 | 포인트 환불 → 재고 해제 순서로 복구 ([시나리오 1](docs/scenarios/01-payment-failure-compensation.md)) |
| DB 저장은 됐는데 메시지가 나가지 않는다 | **Transactional Outbox + Debezium CDC** | 첫 연결 직후 강제 종료하면 7,326건 중 2,167건을 잃던 것을 재현하고, 설정을 바꿔 0건 ([시나리오 5](docs/scenarios/05-connector-outage.md)) |
| 같은 메시지가 여러 번 온다 | **멱등 컨슈머** (메시지 id + 주문별 처리 기록) | 전부 다시 보내도 재고·포인트·응답 변화 0건 ([시나리오 3](docs/scenarios/03-duplicate-delivery.md)) |
| 결제 응답이 없는데 돈은 나갔을 수 있다 | 실패가 아니라 **"결과 모름"** 으로 두고 PG 조회로 확정 | 포기한 뒤 늦게 승인되면 자동 환불 ([시나리오 2](docs/scenarios/02-payment-timeout.md)) |
| 인기 상품 한 행에 주문이 몰려 줄을 선다 | 재고 커맨드를 **묶어서 한 번에 커밋** | 인스턴스 하나에서 약 145 → 433~637건/s ([시나리오 18](docs/scenarios/18-hot-stock-lock.md)) |
| 배포할 때마다 API·로그인이 35~40초 끊긴다 | ALB 에 포트 두 개를 등록해 **번갈아 롤링** | 배포 네 번 동안 1초마다 재서 끊김 0건 ([시나리오 35](docs/scenarios/35-ec2-edge-rolling.md)) |

처리량은 로컬에서, 배포 끊김은 운영 환경에서 쟀다. 재현 방법과 조건은 각 시나리오에 있다.

## 더 보기

- [아키텍처](docs/architecture.md): 서비스·토픽·Saga·인증 흐름을 한 문서로
- [왜 이 규모에 MSA 인가](docs/adr/0000-why-msa.md): 모놀리스로 충분하지만 나눈 이유
- [시나리오](#시나리오) · [설계 결정(ADR)](#설계-결정-adr) · [운영 환경](#운영-환경-aws) · [실행](#실행) · [기술 스택](#기술-스택)
- [브리프](docs/commerce-msa-portfolio-brief.md)(전체 계획) · [PROGRESS](docs/PROGRESS.md)(진행 현황) · [단계별 기록](#단계별-기록)

## 화면

| 화면 | 할 수 있는 것 |
|---|---|
| 사용자 (`apps/web`) | 헤더(검색·장바구니 개수·주문 내역·내 정보 메뉴), 카테고리 메뉴, 상품 카드 그리드(이미지·가격·재고 상태), 검색(가격·정렬), 상품 상세(수량·장바구니·바로 주문), 장바구니(가격 변경 표시), 주문(쿠폰 선택), 주문 상세의 Saga 진행 타임라인·주문 취소, 쿠폰함(받기·내 쿠폰), 포인트·결제 내역·알림, 로그인 기기 |
| 관리자 (`apps/admin`) | 상품 등록·수정(이름·설명·가격·판매 여부·카테고리), 대표 이미지 업로드(jpg·png·webp 2MB), 재고 입고·차감, 관리 이력, 쿠폰 만들기·발급·사용 현황, 결제 결과 바꾸기(거절·지연) |
| 인증 (`apps/auth`) | 로그인·회원가입(SSO, 이메일 코드 인증), 로그인 기기 목록·다른 기기 로그아웃 |

화면은 토큰을 모른다. 같은 출처의 `/api/**` 를 Gateway 세션 쿠키(httpOnly)로 부르고, Gateway(BFF)가 토큰을 붙여 서비스로 넘긴다 ([ADR 0017](docs/adr/0017-auth-sas-gateway-bff-spa.md)). 명령과 구조는 [frontend/README.md](frontend/README.md).

## 아키텍처

서비스·저장소·토픽 표, 주문 Saga·인증 시퀀스, outbox·멱등·검색 흐름은 [docs/architecture.md](docs/architecture.md) 에 한 문서로 모아 두었다. 아래는 전체 그림.

```mermaid
flowchart LR
    browser([브라우저]) --> edge[Caddy / k8s edge]
    edge -- "화면 경로" --> spa[SPA 3개\nweb · admin · auth]
    edge -- "/api/** · /oauth2/** · /logout" --> gw[gateway · BFF\n세션 → 토큰 릴레이\nJWT 1차 검증 · 역할 · rate limit]
    edge -- "로그인 화면 · OIDC" --> auth[auth-service · SAS\nauth_db · Redis\nSSO 세션 · JWT 발급 · JWKS]
    gw -- "토큰 교환·갱신" --> auth
    gw -- "/orders (JWT 재검증)" --> order
    gw -- "/products · /admin/products" --> product[product-service\nproduct_db\n상품 · 가격 · 카테고리 · 관리 이력]
    product -- "대표 이미지" --> rustfs[(RustFS\nS3 API)]
    order -. "주문 때 가격 동기 조회\n(ADR 0016)" .-> product
    product -. "products 테이블 CDC\n(Debezium, ADR 0010)" .-> kafka
    gw -- "/search (공개)" --> search[search-service\nElasticsearch]
    kafka -. product.cdc.products .-> search

    subgraph order-service [order-service · 오케스트레이터]
        order[Order API · 장바구니] --> odb[(order_db\norders · order_sagas · outbox\nprocessed_message)]
        timeout[단계 타임아웃 스캔\n재전송 · 포기 후 보상] --> odb
    end

    odb -- "outbox relay\nDebezium CDC (옵션: 스케줄러)" --> kafka{{Kafka}}
    order -- "inventory.command\nReserveStock / ReleaseStock / ReturnStock" --> kafka
    order -- "point.command\nUsePoint / RefundPoint" --> kafka
    order -- "payment.command\nPay / CancelPayment" --> kafka
    kafka -- "*.reply" --> order

    kafka --> inventory[inventory-service\ninventory_db]
    kafka --> point[point-service\npoint_db]
    kafka --> payment[payment-service\npayment_db · 가짜 PG·토스\n서킷 브레이커 · 조회 보정 · 환불]
    inventory -- inventory.reply --> kafka
    point -- point.reply --> kafka
    payment -- payment.reply --> kafka
    payment -- "payment.events\nRefundStarted / RefundCompleted / RefundFailed" --> kafka

    order -- "order.events\nOrderCompleted / OrderCancelled" --> kafka
    auth -- "auth.events\nUserRegistered" --> kafka
    kafka -. 코레오그래피 .-> notification[notification-service\nnotification_db]
    kafka -. "판매 확정" .-> inventory
    kafka -. "환불 상태" .-> order
    kafka -. "가입 → 포인트 계정" .-> point
    kafka -. "가입 → 신규가입 쿠폰" .-> coupon
    kafka -. "처리 불가 → *.DLT" .-> dlt[(DLT 토픽)]
    dlt -. "scripts/dlt.sh replay" .-> kafka
```

```
정방향:       RESERVING_STOCK -> USING_COUPON -> USING_POINT -> AWAITING_PAYMENT -(결제 인증)-> PAYING -> COMPLETED
보상:         (실패) -> REFUNDING_POINT -> RESTORING_COUPON -> RELEASING_STOCK -> CANCELLED
결제 대기:    AWAITING_PAYMENT -(시간 지남·사용자 취소)-> REFUNDING_POINT -> RESTORING_COUPON -> RELEASING_STOCK -> CANCELLED
결제 포기:    PAYING -(응답 없음)-> CANCELLING_PAYMENT -> REFUNDING_POINT -> RESTORING_COUPON -> RELEASING_STOCK -> CANCELLED
완료 후 취소: COMPLETED -> PARTIAL_REFUNDING_PAYMENT -> PARTIAL_REFUNDING_POINT -> PARTIAL_RESTORING_COUPON
              -> PARTIAL_RETURNING_STOCK -> COMPLETED (남은 줄 있음) / CANCELLED (모든 줄 취소)
```

- 모든 메시지는 outbox 를 거친다: 비즈니스 변경 + outbox 저장 = 한 트랜잭션, relay 가 Kafka 로 발행. relay 는 Debezium Outbox Event Router([infra/connect](infra/connect), 기본) 또는 스케줄러([libs/outbox](libs/outbox), 옵션) ([ADR 0004](docs/adr/0004-debezium-outbox-relay.md))
- 메인 Saga 는 order-service 가 상태 머신(`OrderSaga`)으로 오케스트레이션, 후속 처리는 `order.events` 코레오그래피 ([ADR 0003](docs/adr/0003-orchestration-for-main-saga.md)). 주문 취소는 같은 Saga 의 취소 단계 ([ADR 0020](docs/adr/0020-order-cancellation.md))
- 메시지 키 = `orderId` (주문 단위 순서 보장), 커맨드·응답·이벤트 토픽 분리, 스키마는 필드 추가만 ([ADR 0005](docs/adr/0005-message-key-and-topic-rules.md))
- 멱등 컨슈머 두 겹: 같은 메시지의 재전달은 `processed_message`(헤더 `id`)로 건너뛰고, 내용이 같은 재요청은 주문별 처리 기록으로 한 번만 반영 ([ADR 0006](docs/adr/0006-idempotent-consumer.md)). 일시 오류는 제자리 재시도, 처리할 수 없는 메시지는 `<토픽>.DLT` ([ADR 0012](docs/adr/0012-retry-in-place-and-dlt.md))
- 결제처럼 돈을 바꾸는 외부 호출이 타임아웃이면 실패가 아니라 "결과 모름"으로 두고 PG 조회로 확정, 늦은 승인은 자동 환불 ([ADR 0007](docs/adr/0007-saga-timeout.md))
- 서비스 간 상태 변경은 메시지로만. 동기 조회는 주문 때 상품 가격 하나(타임아웃, 화면 가격과 다르면 409) ([ADR 0016](docs/adr/0016-order-price-sync-query.md))
- 상품 검색은 CQRS: products 테이블 CDC → search-service 가 Elasticsearch 에 외부 버전(LSN)으로 색인해 순서·중복을 처리 ([ADR 0010](docs/adr/0010-product-search-cqrs-table-cdc.md))
- 인증: auth-service(SAS)가 로그인·SSO 세션·JWT(RS256) 발급, Gateway(BFF)가 세션에 토큰을 두고 서비스로 릴레이, 서비스마다 다시 검증하고 토큰 `sub` 로 소유권을 본다 ([ADR 0017](docs/adr/0017-auth-sas-gateway-bff-spa.md), [ADR 0008](docs/adr/0008-auth-self-issued-jwt.md))
- 관측성: outbox 행의 `traceparent` 를 Kafka 헤더로 옮겨 주문 한 건이 trace 하나. Saga·결제·outbox 메트릭, lag·DLT·slot 적체 경보, Grafana 대시보드 ([ADR 0013](docs/adr/0013-observability.md))
- 서비스 내부는 헥사고날 + DDD 애그리거트, ArchUnit 으로 의존 방향 검사 ([ADR 0002](docs/adr/0002-persistence-domain-jpa-separation.md), [ADR 0015](docs/adr/0015-context-map-and-glossary.md)). 서비스별 DB·계정 분리 ([ADR 0001](docs/adr/0001-monorepo-independent-deploy.md)). 밖으로 나가는 id 는 UUIDv7 ([ADR 0018](docs/adr/0018-uuidv7-ids.md))

### 운영 환경 (AWS)

[app.klmin.dev](https://app.klmin.dev) 가 도는 모양이다. 화면은 CloudFront → S3, 서버 경로는 CloudFront → ALB → EC2 한 대(Docker Compose)로 간다. main 에 머지하면 GitHub Actions 가 이미지를 GHCR 에 올리고 SSM 으로 서버에 배포 명령을 보낸다. 자세한 것은 [deploy/ec2](deploy/ec2/README.md).

![운영 환경 인프라 구성도: CloudFront, S3, ALB, EC2 안의 서비스와 데이터 저장소, 외부 서비스, 배포 흐름](docs/images/infra-ec2.png)

## 실행

### 한 번에 (컨테이너)

```bash
./gradlew bootJar
docker compose -f infra/docker-compose.yml -f infra/docker-compose.app.yml up -d --build --wait
# 사용자 http://localhost, 관리자 http://admin.localhost, 로그인 http://auth.localhost (밖으로는 Caddy :80 하나)

docker compose --env-file infra/app-path.env -f infra/docker-compose.yml -f infra/docker-compose.app.yml up -d --build --wait
# 경로 방식: http://localhost/, /admin/, /auth/
```

### 하나씩 (개발)

```bash
docker compose -f infra/docker-compose.yml up -d --wait     # Postgres, Kafka, Kafka UI(:8989), Redis(:6380), Elasticsearch(:9200), RustFS(:9100, 콘솔 :9101), Mailpit(받은 메일 :8025), 가짜 구글·카카오·네이버(:8099), Alloy·Tempo·Loki·Prometheus(:9091)·Grafana(:3030)
./gradlew :services:inventory-service:bootRun              # 8082   (각각 다른 터미널에서)
./gradlew :services:point-service:bootRun                  # 8083
./gradlew :services:payment-service:bootRun                # 8084
./gradlew :services:order-service:bootRun                  # 8081
./gradlew :services:notification-service:bootRun           # 8085 (선택)
./gradlew :services:auth-service:bootRun                   # 8086 로그인·가입·토큰 (SAS). 소셜 로그인까지 보려면 infra/mock-oidc.env 머리 주석대로
./gradlew :services:product-service:bootRun                # 8087 상품·가격·카테고리·이미지 (RustFS)
./gradlew :services:search-service:bootRun                 # 8089 상품 검색 (Elasticsearch)
./gradlew :services:gateway:bootRun                        # 8000 Gateway (BFF 로그인 /oauth2/**, /api/**)
scripts/register-connectors.sh                             # 서비스가 다 뜬 뒤 Debezium 커넥터 등록(outbox·상품 검색). 등록하기 전에는 주문·가입이 롤백된다. 일부 서비스만 띄우면 CONNECTORS="order-outbox …" 로 고르거나, 서비스를 OUTBOX_RELAY_ENABLED=true(스케줄러 relay)로 띄운다
(cd frontend && pnpm install && pnpm dev:web)              # 사용자 화면 http://localhost:5173
(cd frontend && pnpm dev:admin)                            # 관리자 화면 http://localhost:5174
(cd frontend && pnpm dev:auth)                             # 인증 화면 http://localhost:5175 (로컬 issuer 라 로그인하려면 필요)
```

### API·스크립트

스크립트는 SAS 의 스크립트용 공개 클라이언트로 시드 사용자 토큰을 받아 Gateway 를 Bearer 로 부른다. 고정 UUID 는 [scripts/lib/products.sh](scripts/lib/products.sh)·[scripts/lib/users.sh](scripts/lib/users.sh).

```bash
source scripts/lib/products.sh
TOKEN=$(source scripts/lib/auth.sh && access_token 1)     # 시드 사용자 user1
curl -X POST localhost:8000/api/orders -H "Authorization: Bearer $TOKEN" -H 'Content-Type: application/json' \
  -H "Idempotency-Key: $(uuidgen)" \
  -d "{\"lines\":[{\"productId\":\"$PRODUCT_KEYBOARD\",\"quantity\":2,\"unitPrice\":39000}],\"pointAmount\":500}"
  # unitPrice 는 화면에서 본 가격. 서버 가격과 다르면 409, 같은 키로 다시 보내면 처음 주문
curl localhost:8000/api/orders/<orderId> -H "Authorization: Bearer $TOKEN"                 # PENDING -> COMPLETED
curl localhost:8000/api/orders/<orderId>/saga -H "Authorization: Bearer $TOKEN"            # Saga 단계 타임라인 (본인 주문만)
curl -X POST localhost:8000/api/orders/<orderId>/cancel -H "Authorization: Bearer $TOKEN"  # 주문 취소 (접수 202)
curl -G localhost:8000/api/search/products --data-urlencode 'q=마우스' -d category=digital  # 상품 검색 (공개)
scripts/smoke-saga.sh                                      # 정상·품절·결제 실패 보상·소유권 검사
scripts/smoke-order-cancel.sh                              # 완료 후 취소·결제 중 취소·남의 주문
scripts/smoke-refund-status.sh                             # 환불 거절 → 실패 표시 → 재시도 → 완료
scripts/dlt.sh list inventory.command.DLT                  # 처리 못 한 메시지와 원인 (replay 로 재처리)
```

다른 스모크·측정 스크립트(`smoke-*.sh`, `measure-*.sh`)는 시나리오 문서마다 적혀 있다.

- JDK 25 는 Gradle 툴체인이 자동으로 받는다
- 시드 데이터(로컬 개발용)
  - 로그인: `user1`~`user4`, `admin`(관리자), 비밀번호 `local-dev-pass`. auth-service 의 기본은 시드 없음이고 로컬·CI 만 `AUTH_FLYWAY_LOCATIONS=classpath:db/migration,classpath:db/dev-seed` 로 켠다
    - `bootRun`·compose 전체 실행·kind 스크립트는 켜져 있다. `java -jar` 나 IDE 로 직접 띄울 때는 위 환경 변수를 준다
    - 시드를 넣은 DB 를 이 값 없이 띄우면 Flyway 가 `Detected applied migration not resolved locally: dev seed users.` 로 시작을 거부한다. 환경 변수를 켜고 다시 띄운다
  - 포인트: user1~3 10,000P, user4 0P, 새로 가입하면 1,000P (auth.events → point-service)와 신규가입 쿠폰 한 장(3만 원 이상 3,000원 할인, auth.events → coupon-service)
  - 상품 55개(카테고리별, 상품 사진 포함): 1~3 재고 100, 4 재고 1, 5 품절, 6~55 재고 50
- 기존 환경에 후속 9 를 올렸다면 `scripts/resend-product-cdc.sh` 로 상품 행을 다시 보내야 검색에 카테고리·이미지가 나온다

k8s 배포는 [deploy/README.md](deploy/README.md), CI·배포 워크플로는 [docs/ci-cd.md](docs/ci-cd.md).

## 시나리오

| # | 시나리오 | 결과 |
|---|---|---|
| 0 | [기본 흐름: 주문 → 재고 예약 → 확정 / 품절 거절 / 남의 주문 조회 404](docs/scenarios/00-basic-flow.md) | 통과 (CI `e2e`) |
| 1 | [결제 실패 → 포인트 환불 → 재고 해제 (보상 순서)](docs/scenarios/01-payment-failure-compensation.md) | 통과 (CI `e2e`) |
| 2 | [결제 타임아웃 → PG 조회로 확정 / 오래 걸리면 결제 취소·보상 + 늦은 승인 자동 환불](docs/scenarios/02-payment-timeout.md) | 통과 (로컬, CI `e2e`) |
| 3 | [중복 전달: 오프셋 되감기 → 재고·포인트·응답 중복 0건](docs/scenarios/03-duplicate-delivery.md) | 통과 (로컬, CI `e2e`) |
| 4 | [참여 서비스 다운 → 복구 후 이어서 완료 / 오래 다운되면 재전송 포기 후 역순 보상](docs/scenarios/04-service-down.md) | 통과 (로컬, CI `e2e`) |
| 5 | [Debezium 커넥터 중단 → 재개 후 유실 0, slot WAL 적체와 heartbeat](docs/scenarios/05-connector-outage.md) | 통과 (로컬, CI `e2e` debezium) |
| 6 | [poison message → DLT 격리(파티션 안 막힘) → 원인 확인 → 재처리 한 번만 반영](docs/scenarios/06-poison-message-dlt.md) | 통과 (로컬, CI `e2e`) |
| 7 | [relay 비교: 스케줄러 vs Debezium, Saga 완료 지연·DB 부하](docs/scenarios/07-relay-comparison.md) | 측정 (로컬, CI `e2e`) |
| 8 | [알림 서비스 다운 → 주문은 정상 완료, 복구 후 밀린 이벤트 처리](docs/scenarios/08-notification-down.md) | 통과 (CI `e2e`) |
| 9 | [인증: JWT 로 남의 주문 404·Gateway·서비스 이중 검증·rate limit](docs/scenarios/09-auth-refresh-reuse.md) (9a~9e 자체 refresh 회전은 후속 5 에서 지움 → 시나리오 19) | 통과 (로컬, CI `e2e`) |
| 10 | [주문 Idempotency-Key: 같은 키 재요청·동시 5번 → 주문 1건, 다른 본문 422 / 내 주문·결제 목록](docs/scenarios/10-order-idempotency.md) | 통과 (CI `e2e`) |
| 11 | [분산 트레이싱: Saga 한 건이 서비스 다섯 개를 지나도 trace 하나, 주문 id 로 검색, 결제 보정 뒤 응답도 같은 trace](docs/scenarios/11-distributed-tracing.md) | 통과 (로컬, CI `e2e`) |
| 12 | [메트릭·경보: 깨진 메시지·PG 지연을 넣으면 DLT·결제 UNKNOWN·재전송 포기 경보가 firing](docs/scenarios/12-metrics-alerts.md) | 통과 (로컬, CI `e2e`) |
| 13 | [가입 → auth.events(UserRegistered, outbox) → 포인트 계정 하나·가입 축하 1,000P → 그 포인트로 주문, 신규가입 쿠폰 한 장](docs/scenarios/13-signup-point-account.md) | 통과 (CI `e2e`) |
| 14 | [목록에서 본 가격과 주문 때 가격이 다름 → 409 + 지금 가격 → 같은 키로 새 가격 주문(스냅샷), 판매 중지 422, 장바구니 가격 변경 표시·장바구니 주문](docs/scenarios/14-price-change.md) | CI `e2e` |
| 15 | [PG 장애가 이어지면 서킷 브레이커가 열려 결제 즉시 실패·보상, 복구 후 시험 호출로 닫힘](docs/scenarios/15-pg-circuit-breaker.md) | CI `e2e` |
| 16 | [상품 테이블 CDC: products 변경이 product.cdc.products 로 (키 = 상품 id, 변경 후 행, 헤더 __lsn)](docs/scenarios/16-product-cdc.md) | CI `e2e`·`k8s` |
| 17 | [상품 검색: 가격 변경·판매 중지가 몇 초 안에 검색에 반영, 옛 변경 무시, ES 중단 중 검색만 503 → 재개 후 따라잡음, 카테고리 필터·이미지 경로](docs/scenarios/17-product-search.md) | CI `e2e`·`k8s` |
| 18 | [인기 상품 재고 락: 한 상품에 몰린 예약은 약 150건/s 에서 막히고 인스턴스를 늘려도 그대로(락 대기), 상품이 나뉘면 늘어남 → 조건부 UPDATE 를 트랜잭션 끝에 두어(ADR 0023) 인스턴스 3개에서 약 153 → 217건/s → 커맨드를 묶어 한 번에 커밋(ADR 0027) 인스턴스 하나에서 약 145 → 433 ~ 637건/s, 인기 상품 한 행은 인스턴스를 늘려도 그대로](docs/scenarios/18-hot-stock-lock.md) | 측정 (로컬) |
| 19 | [SSO·로그아웃(이 기기만)·로그인 기기(다른 기기 로그아웃 → 그 기기 refresh 거절·Gateway 세션 바로 끝남·로그인 화면)·클라이언트 인증 키 교체](docs/scenarios/19-sso-logout-devices.md) | CI `browser-e2e`·`compose`·`k8s`, 통합 테스트 |
| 20 | [주문 취소: 완료된 주문은 결제 환불 → 포인트 환불 → 재고 반환, 결제 중 취소는 승인 응답을 기다렸다 보상, 남의 주문 404](docs/scenarios/20-order-cancel.md) | CI `e2e`(두 relay 모드), 단위·통합 테스트 |
| 21 | [부분 취소·반품: 완료된 주문의 줄 단위 취소가 결제 부분 환불 → 포인트 부분 환불 → 재고 줄 반환으로, 현금 먼저, 늦은 앞 취소 건 응답 무시, 마지막 줄까지 취소하면 주문 취소, 완료 후 7일 기한](docs/scenarios/21-partial-cancel.md) | 단위·통합 테스트, CI `browser-e2e` |
| 22 | [품절 검색 읽기 모델: 재고 전환(0 ↔ 1 이상)이 inventory.events 로 몇 초 안에 검색 `inStock` 에 반영, `inStockOnly` 로 품절 제외, 옛 이벤트 무시](docs/scenarios/22-stock-availability-search.md) | CI `e2e`·`k8s` |
| 23 | [재입고 알림: 품절 상품에 신청 → 관리자 입고 → inventory.events → notification 이 신청자에게 한 번 알림, 살 수 있으면 신청 409, 옛 이벤트 무시, 다시 품절되면 새 신청](docs/scenarios/23-restock-notification.md) | CI `e2e`·`k8s`, `browser-e2e` |
| 24 | [쿠폰 사용 단계: 재고 → 쿠폰 → 포인트 → 결제, 할인액 불일치·결제 실패 보상에서 쿠폰 복원, 같은 쿠폰 동시 주문은 하나만, 선착순 N 장, 부분 취소는 할인 몫만큼 덜 환불하고 나머지 취소에서 쿠폰 복원](docs/scenarios/24-coupon.md) | CI `e2e`·`k8s`, 단위·통합 테스트 |
| 25 | [refresh token 회전·재사용 감지(옛 토큰이면 그 로그인을 끊음)·절대 수명, 같은 세션의 동시 API 는 갱신 한 번](docs/scenarios/25-refresh-rotation.md) | CI `compose`, 단위·통합 테스트 |
| 26 | [로그인 잠금을 아이디 + 클라이언트 IP 로: 남이 다른 IP 에서 틀려도 내 로그인은 그대로, 여러 IP 로 나눈 대입은 아이디 전체 문턱](docs/scenarios/26-login-lock-per-client.md) | 단위·통합 테스트 |
| 27 | [Redis(세션 저장소)가 다시 뜨거나 멈춰도 로그인이 끝나지 않는다: 재시작 뒤 세션 유지, 멈춘 동안 503 + `Retry-After`·쿠키 그대로, 복구 뒤 같은 쿠키로 200, 로그인 fail-closed·실패 횟수 유지](docs/scenarios/27-redis-outage.md) | `scripts/smoke-redis-outage.sh` (compose CI) |
| 28 | [기기를 로그아웃하면 그 로그인의 Bearer 토큰도 바로 401, 화면 세션도 401, 다른 기기 토큰은 그대로](docs/scenarios/28-bearer-revocation.md) | `scripts/smoke-bearer-revocation.sh` (compose CI) |
| 29 | [토스 테스트 결제: 결제 대기 → 결제위젯 인증 → 승인 → 주문 완료, 결제하지 않으면 10분 뒤 보상, 완료 후 취소는 토스 취소로 환불](docs/scenarios/29-toss-test-payment.md) | 운영(EC2)에서 사람이 한 번 (마지막 인증은 자동화 안 함) |
| 30 | [환불 상태: PG 가 환불을 거절해도 취소·포인트·재고는 끝나고 환불만 `FAILED` → 관리자 재시도 → `REFUNDED`, 결제 중 취소의 통째 환불](docs/scenarios/30-refund-status.md) | 통과 (로컬), CI `e2e` |
| 31 | [가입 이메일 인증: 메일로 받은 6자리 코드로만 가입, 재요청 제한, 틀린 코드·다른 이메일·쓴 코드 거절](docs/scenarios/31-email-verification.md) | 통과 (CI `e2e`) |
| 32 | [비밀번호 재설정: 메일로 받은 코드로만 변경, 가입 여부를 알리지 않음, 바꾸면 모든 기기 로그아웃](docs/scenarios/32-password-reset.md) | 통과 (CI `e2e`) |
| 33 | [소셜 로그인: 이메일 코드·닉네임으로 가입, 다음부터 바로 로그인, 가입된 이메일은 코드 확인 뒤 연결](docs/scenarios/33-social-login.md) | 통과 (로컬), CI `e2e` |
| 34 | [내 계정: 닉네임 변경, 연결을 눌러야만 소셜 계정이 붙음, 다른 회원 것은 거절, 하나뿐인 로그인 수단은 해제 거절](docs/scenarios/34-my-account.md) | 통과 (로컬), CI `e2e` |
| 35 | [EC2 배포 때 Gateway·auth-service 끊김: 호스트 포트 두 개를 번갈아 롤링, 바깥에서 1초마다 측정](docs/scenarios/35-ec2-edge-rolling.md) | 첫 배포는 서비스마다 502 5건(예상), 그 뒤 배포 네 번은 끊김 0건 (운영에서 측정) |
| 36 | [판매순: 완료된 주문의 최근 판매 수량이 sales.events 로 검색 `sort=sales` 에 반영, 옛 이벤트 무시, 취소하면 빠짐](docs/scenarios/36-sales-sort.md) | CI `e2e` |

화면 흐름(로그인·상품 등록·이미지 업로드·카탈로그·장바구니·주문·취소)은 CI `browser-e2e`(Playwright)가 돈다.

## 설계 결정 (ADR)

- [0000 왜 MSA인가: 이 규모는 모놀리스로 충분하지만 분산 정합성을 검증하려고 나눴다 (메인 Saga 방식 대안 비교)](docs/adr/0000-why-msa.md)
- [0001 모노레포 + 서비스별 독립 실행·배포](docs/adr/0001-monorepo-independent-deploy.md)
- [0002 영속성: 도메인 모델과 JPA 엔티티 분리](docs/adr/0002-persistence-domain-jpa-separation.md)
- [0003 메인 주문 Saga는 오케스트레이션, 후속 처리는 코레오그래피](docs/adr/0003-orchestration-for-main-saga.md)
- [0004 Outbox relay: 기본은 Debezium(CDC), 스케줄러는 옵션](docs/adr/0004-debezium-outbox-relay.md)
- [0005 Kafka 메시지 키 = orderId, 커맨드·응답·이벤트 토픽 분리, 스키마 호환 규칙](docs/adr/0005-message-key-and-topic-rules.md)
- [0006 멱등 컨슈머: 메시지 ID 기록 + 주문별 기록, 두 겹](docs/adr/0006-idempotent-consumer.md)
- [0007 Saga 타임아웃과 결제 타임아웃 보정: 재전송 후 포기하면 역순 보상, 결제는 PG 조회로 확정하고 늦은 승인은 자동 환불](docs/adr/0007-saga-timeout.md)
- [0008 인증: JWT(RS256 + JWKS), 서비스마다 재검증·`sub` 로 소유권](docs/adr/0008-auth-self-issued-jwt.md) (발급자·refresh token·토큰 전달은 0017 로 대체)
- [0010 상품 검색 CQRS: Debezium 테이블 CDC → search-service → Elasticsearch, 외부 버전(LSN)으로 멱등·순서](docs/adr/0010-product-search-cqrs-table-cdc.md)
- [0011 프론트엔드: Next.js 서버 BFF](docs/adr/0011-frontend-nextjs-bff-session.md) (대체됨 → 0017)
- [0012 실패 처리: 일시 오류는 제자리 재시도, 영구 오류는 DLT + 재처리 도구 (retry 토픽 미사용)](docs/adr/0012-retry-in-place-and-dlt.md)
- [0013 관측성: Saga 한 건을 trace 하나로(outbox 를 거쳐도 trace 문맥을 잇는다), 정합성이 깨지기 전에 경보](docs/adr/0013-observability.md)
- [0014 k8s 배포: Helm 차트 하나, Kafka 는 Strimzi, relay 는 Strimzi KafkaConnect 의 Debezium, GitOps 는 ArgoCD, edge 는 Gateway API, 검증은 CI 의 kind](docs/adr/0014-k8s-deployment.md)
- [0015 컨텍스트 맵과 용어집, 쓰지 않기로 한 DDD 전술 패턴(도메인 이벤트 객체·이벤트 소싱·JPA Auditing)](docs/adr/0015-context-map-and-glossary.md)
- [0016 주문 가격: product-service 를 동기 조회하고 화면 가격과 다르면 409, 장바구니는 order-service](docs/adr/0016-order-price-sync-query.md)
- [0017 인증 재구성: auth-service 를 Spring Authorization Server(OIDC IdP)로, Gateway 를 BFF 로, 화면을 SPA 3개로](docs/adr/0017-auth-sas-gateway-bff-spa.md)
- [0018 사용자·상품·알림 id 를 UUIDv7 로 (출시 전 일괄 변경)](docs/adr/0018-uuidv7-ids.md)
- [0019 관리자 재고 조정: inventory 관리자 API 로 입고·차감 (증감 + 이력 + 요청 키)](docs/adr/0019-admin-stock-adjustment.md)
- [0020 주문 취소: 진행 중이면 다음 응답에서 보상으로, 완료 후면 같은 Saga 의 취소 단계로](docs/adr/0020-order-cancellation.md)
- [0021 상품 카탈로그: 카테고리·대표 이미지(RustFS)·상품 상세, 화면 개편](docs/adr/0021-product-catalog-images.md)
- [0022 타임아웃 재전송·결제 보정도 주문의 trace 에 잇는다: Saga·결제 행에 마지막 trace 문맥 저장](docs/adr/0022-saga-trace-continuity.md)
- [0023 재고 예약은 잠그지 않고 확인하고, 조건부 UPDATE 를 트랜잭션 끝에 둔다](docs/adr/0023-stock-reserve-conditional-update.md)
- [0024 부분 취소·반품: 완료된 주문의 줄 단위 취소를 같은 Saga 의 취소 건으로, 현금부터 환불, 완료 후 7일](docs/adr/0024-partial-cancellation-and-return.md)
- [0025 품절을 검색 읽기 모델로: inventory 가 재고 있음 ↔ 품절 전환만 이벤트로, search 가 색인에 반영](docs/adr/0025-stock-availability-read-model.md)
- [0026 재입고 알림: notification 이 신청을 갖고, inventory.events 의 "살 수 있음"으로 신청자에게 한 번 알린다](docs/adr/0026-restock-notification.md)
- [0027 인기 상품 재고 처리량: 재고 커맨드를 묶어 한 번에 커밋한다 (실패하면 한 건씩)](docs/adr/0027-inventory-command-batch-commit.md)
- [0028 쿠폰: 새 참여 서비스 coupon-service 와 주문 Saga 의 쿠폰 사용 단계 (정액, 선착순 받기, 전체 취소만 복원)](docs/adr/0028-coupon-saga-step.md)
- [0029 trace·로그는 OpenTelemetry Java agent 가 만든다 (메트릭은 Micrometer → Prometheus 그대로)](docs/adr/0029-opentelemetry-java-agent.md)
- [0030 주문 전 쿠폰 확인: order 가 사용자 토큰으로 coupon 에 묻고, 쓸 수 없으면 409 (확인 실패면 Saga 로)](docs/adr/0030-order-coupon-precheck.md)
- [0031 refresh token 회전: SAS 가 갱신마다 바꾸고 옛 토큰이 오면 그 로그인을 끊는다, Gateway 는 세션마다 갱신을 하나로 묶는다](docs/adr/0031-refresh-token-rotation.md)
- [0032 로그인 잠금을 아이디 + 클라이언트 IP 단위로: 남이 내 계정을 잠그지 못하게](docs/adr/0032-login-lock-per-client.md)
- [0033 Gateway 클라이언트 인증을 공유 시크릿에서 private_key_jwt 로](docs/adr/0033-gateway-private-key-jwt.md)
- [0034 로그아웃한 기기의 Gateway 세션을 OIDC Back-Channel Logout 으로 바로 끝낸다](docs/adr/0034-backchannel-logout.md)
- [0035 전달에 실패한 Back-Channel Logout 을 access token 수명 안에서 다시 보낸다](docs/adr/0035-backchannel-logout-retry.md)
- [0036 Redis 를 다시 띄워도 로그인이 남고, 멈춘 동안은 "잠시 후 다시"로 답한다](docs/adr/0036-redis-session-durability.md)
- [0037 EC2 도 화면마다 도메인(호스트 방식)으로, Caddy 는 남긴다](docs/adr/0037-ec2-host-mode.md)
- [0038 로그아웃한 로그인의 Bearer access token 을 Gateway 가 바로 거절한다](docs/adr/0038-bearer-token-revocation.md)
- [0039 EC2 의 화면 정적 파일을 CloudFront → S3 로](docs/adr/0039-ec2-screens-cloudfront-s3.md)
- [0040 운영 환경의 Loki·Tempo 를 S3 에 저장](docs/adr/0040-observability-s3-storage.md)

## 구성

```
services/      order(오케스트레이터·장바구니), inventory, point, payment(가짜 PG·토스), notification,
               product(상품·가격·카테고리·이미지), search(Elasticsearch), auth(SAS 로그인·토큰), gateway(BFF)
libs/          messaging-contract(메시지 스키마), outbox(저장 + relay)
frontend/      화면 SPA (pnpm workspace): apps/web 사용자, apps/admin 관리자, apps/auth 인증,
               packages/ui 공용 컴포넌트·테마, packages/bff Gateway 호출·로그인 확인. nginx 이미지
tools/         dlt-replay (DLT 조회·재처리 CLI, scripts/dlt.sh)
build-logic/   공통 빌드 설정 (convention plugin)
infra/         로컬 인프라·앱 전체 실행 (docker-compose, Caddy, Kafka Connect, 관측성 설정)
deploy/        k8s 배포 (서비스 이미지, Helm 차트, ArgoCD app-of-apps). deploy/README.md
scripts/       스모크·시나리오·측정 스크립트, 커넥터 등록, DLT 조회·재처리, k8s 배포
docs/          ADR, 시나리오, PROGRESS, 설계 문서
```

## 기술 스택

- 백엔드: Java 25, Spring Boot 4.2, Gradle Kotlin DSL(멀티모듈), Spring for Apache Kafka, Spring Cloud Gateway, Spring Authorization Server, Spring Security(OAuth2 Resource Server, JWT RS256), Resilience4j
- 데이터·메시징: PostgreSQL 18, Flyway, Kafka 4.4(KRaft), Kafka Connect + Debezium, Redis, Elasticsearch, RustFS(S3 API)
- 프론트엔드: Vite, React 19, TypeScript, Tailwind 4, shadcn/ui, React Router, TanStack Query, Vitest, Playwright
- 관측성: OpenTelemetry(OTLP), Grafana Alloy·Tempo·Loki, Prometheus·Alertmanager, Grafana
- 배포: Docker Compose(Caddy), Helm, Strimzi, ArgoCD, kind(CI), EC2(Terraform·GitHub Actions OIDC·SSM 자동 배포), EKS(ArgoCD sync 확인)
- 테스트: JUnit 5, Testcontainers, ArchUnit

## 단계별 기록

3단계(신뢰성)가 완성 기준(`v0.3-reliability`)이고, 그 뒤 후속 1~9 까지 끝났다. 마지막 태그는 `v0.10-catalog`.

| 단계 | 내용 | 태그 |
|---|---|---|
| 1~3 | 기본 흐름, Saga·보상·알림 코레오그래피, 멱등 컨슈머·DLT 재처리·Debezium relay·타임아웃과 결제 결과 모름 보정 | `v0.1-basic-flow` ~ `v0.3-reliability` |
| 후속 1 | 관측성: 주문 한 건 = trace 하나(outbox 를 거쳐도), 메트릭·경보, 로그(Alloy·Tempo·Loki·Prometheus·Grafana) | |
| 후속 2 | 인증 + 프론트엔드 첫 버전, 주문 Idempotency-Key, 가입 → 포인트 계정 | `v0.4-auth-frontend` |
| 후속 3 | k8s: Helm 차트 하나, Strimzi Kafka·KafkaConnect(Debezium), ArgoCD, Gateway API edge, PR 마다 kind 배포·스모크 | `v0.5-k8s` |
| 후속 4 | product-service(서버 가격·장바구니), 결제 서킷 브레이커, 상품 테이블 CDC → search-service(Elasticsearch), 상품 관리 이력 | `v0.6-search-audit` |
| 후속 5 | 인증 재구성: auth-service = Spring Authorization Server(OIDC), Gateway = BFF, 화면 = Vite SPA 3개 | `v0.7-sso-bff` |
| 후속 6 | 밖으로 나가는 id 를 UUIDv7 로 | `v0.8-uuidv7` |
| 후속 7 | 관리자 재고 조정(입고·차감·이력) | |
| 후속 8 | 주문 취소(진행 중이면 다음 응답에서 보상, 완료 후면 결제 환불 → 포인트 환불 → 재고 반환) | `v0.9-order-cancel` |
| 후속 9 | 상품 카탈로그(카테고리·대표 이미지 RustFS·상품 상세)와 화면 개편 | `v0.10-catalog` |
| 후속 10 | 단계 타임아웃 재전송·결제 보정도 주문의 trace 에 잇기 | `v0.11-trace` |
| 후속 11 | 재고 예약 락 보유 시간 줄이기(잠그지 않고 확인, 조건부 UPDATE 를 트랜잭션 끝에): 인기 상품 + 인스턴스 3개 약 153 → 217건/s | `v0.12-stock-lock` |
| 후속 12 | 부분 취소·반품(완료 후 7일 안에 상품 줄 단위, 현금 먼저 환불) | `v0.13-partial-cancel` |
| 후속 13 | 품절 검색 읽기 모델(재고 전환 이벤트 → 검색 `inStock`·품절 제외) + 주문 전 재고 확인(모자라면 409, 확인 실패면 Saga 로) | `v0.14-stock-availability` |
| 후속 14 | 재입고 알림(품절 상품에 신청 → 입고되면 신청자에게 한 번 알림, `inventory.events` 의 두 번째 소비자) | `v0.15-restock-notification` |
| 후속 15 | 인기 상품 재고 처리량: 재고 커맨드를 묶어 한 트랜잭션에서 한 번 커밋(재고 행은 상품 id 순으로 먼저 잠금). 인스턴스 하나 인기 상품 약 145 → 433 ~ 637건/s | `v0.16-batch-commit` |
| 후속 16 | 쿠폰: 새 참여 서비스 coupon-service(정액 쿠폰, 선착순 받기), 주문 Saga 에 쿠폰 사용 단계(재고 다음·포인트 앞)와 복원 보상, 할인을 줄 금액 비율로 나눠 부분 취소에 반영 | `v0.17-coupon` |
| 후속 17 | 관측성 도구 교체·대시보드: trace·로그를 OpenTelemetry Java agent 로(SQL·Redis·HTTP 클라이언트 span, 메트릭은 Micrometer 그대로), 서비스 상세·Kafka·Saga 흐름·주문 따라가기 Grafana 대시보드 | `v0.18-otel-agent` |
| 후속 18 | 주문 전 쿠폰 확인(쓸 수 없는 쿠폰이면 바로 409, 확인 실패면 Saga 쿠폰 단계로) | |
| 후속 19 | refresh token 회전·재사용 감지, Gateway 가 같은 세션의 갱신을 Redis 잠금으로 하나로 | `v0.19-refresh-rotation` |
| 후속 20 | 로그인 잠금을 아이디 + 클라이언트 IP 로(남이 다른 IP 에서 틀려도 내 로그인은 그대로, 여러 IP 로 나눈 대입은 아이디 전체 문턱) | `v0.20-login-lock` |
| 후속 21 | 인증 보강: Gateway 클라이언트 인증을 공유 시크릿에서 `private_key_jwt` 로, 기기 로그아웃 때 OIDC Back-Channel Logout 으로 그 기기의 Gateway 세션을 바로 끝냄 | `v0.21-auth-hardening` |
| 후속 22 | Back-Channel Logout 다시 보내기: 전달에 실패한 기기 로그아웃 알림을 access token 수명(15분) 안에서 간격을 늘려 가며 다시 보냄 | |
| 후속 23 | Redis 장애 때 재로그인 줄이기: AOF 영속화로 재시작에도 로그인·잠금 유지, 멈춘 동안은 로그아웃 대신 503 + `Retry-After`(화면은 "잠시 후 다시", 로그인 잠금은 fail-closed) | `v0.23-redis-durability` |
| 후속 24 | Bearer 토큰 바로 끊기: 기기를 로그아웃하면 그 기기의 Bearer access token 도 Gateway 가 바로 401(access token `sid` + Back-Channel Logout 을 Redis 폐기 목록에) | `v0.24-bearer-revocation` |
