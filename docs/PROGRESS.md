# 진행 현황과 다음 작업

이어서 작업할 때 이 문서부터 본다. 설계 배경은 [브리프](commerce-msa-portfolio-brief.md), 결정 이유는 [ADR](adr/), 시나리오별 재현·결과는 [scenarios](scenarios/), 작업·리뷰 규칙은 [AGENTS.md](../AGENTS.md).

- 마지막 갱신: 2026-12-24 (후속 30 [ADR 0044](adr/0044-social-login-email-verification.md) 44-5: EC2 에서 이메일 인증(Resend)·소셜 로그인 세 회사를 켬. 배포 끊김은 gateway 도 0건([시나리오 35](scenarios/35-ec2-edge-rolling.md) 35c). 앞서 2026-12-24 ([ADR 0046](adr/0046-ec2-edge-rolling-port-pair.md) 두 번째 롤링 배포 기록([시나리오 35](scenarios/35-ec2-edge-rolling.md) 35b): auth-service 끊김 0건. gateway 는 바뀌는 다음 배포에서 확인. 앞서 2026-12-24 (후속 30 [ADR 0044](adr/0044-social-login-email-verification.md) 44-5: EC2 메일을 SES 대신 Resend(SMTP, STARTTLS)로 보내게 바꿈(SES 는 선택으로 남김). 이메일 인증·소셜 로그인은 아직 꺼져 있음. 앞서 2026-12-24 (ADR [0039](adr/0039-ec2-screens-cloudfront-s3.md)·[0042](adr/0042-ec2-edge-single-cloudfront-no-caddy.md) 채택: 실제 AWS 적용·확인이 끝나 문서 상태를 맞춤. 앞서 2026-12-24 ([ADR 0046](adr/0046-ec2-edge-rolling-port-pair.md) 46-3 첫 배포 기록([시나리오 35](scenarios/35-ec2-edge-rolling.md)): 예상한 대로 서비스마다 8~10초 구간에서 502 5건. 끊김 0건은 다음 배포에서 확인. 앞서 2026-12-24 ([ADR 0046](adr/0046-ec2-edge-rolling-port-pair.md) 46-3: EC2 에서 Gateway·auth-service 도 호스트 포트 두 개를 번갈아 롤링(`rollout.sh`). ALB 가 새 포트를 보는 것을 확인한 뒤에만 옛 것을 내림. 앞서 2026-12-24 ([ADR 0046](adr/0046-ec2-edge-rolling-port-pair.md) 46-2: ALB 대상 그룹에 포트를 하나씩 더(8001·8087), 헬스체크는 readiness. Terraform 과 콘솔 절차. 실제 AWS 는 사용자가 콘솔로. 앞서 2026-12-24 ([ADR 0046](adr/0046-ec2-edge-rolling-port-pair.md) 46-1: Gateway·auth-service 가 종료할 때 ALB 가 뺄 때까지 요청을 계속 받는 대기(`TrafficDrain`, 기본 0이라 아직 동작은 같음). 앞서 2026-12-24 (CI: Maven Central 429 로 CI·release 가 실패하던 것을 줄임. 의존성을 약 1분까지 다시 받고(`gradle.properties`), 일부만 빌드할 때 캐시를 지우지 않음. 앞서 2026-12-24 (EC2 에 후속 30 앞단 경로 적용 기록(4-9절): ALB 규칙 15, CloudFront 동작 `/account/*`·`/social/*`. 44-5 코드까지 배포했고 이메일 인증·소셜 로그인은 아직 꺼져 있음. 앞서 2026-12-23 (Gateway: Redis 가 멀쩡한데 세션 읽기가 가끔 2초 멈춰 503 이 되던 것을 고침(Lettuce 버그 우회, `RedisAutoReadConfig`, ADR 0036 23-2 메모). 앞서 2026-12-23 (EC2 42-2 적용 기록(4-9절), 토스 테스트 결제를 EC2 에서 끝까지 확인([시나리오 29](scenarios/29-toss-test-payment.md)), [ADR 0043](adr/0043-toss-payments-test-integration.md) 채택. 앞서 2026-12-23 (후속 30 [ADR 0044](adr/0044-social-login-email-verification.md) 44-5 코드: SES 발송 어댑터, EC2 에서 이메일 인증·소셜 로그인·내 계정을 켜는 Terraform 변수(기본 꺼짐). 실제로 켜고 세 회사와 확인하는 것이 남음. 앞서 2026-12-23 (코드 검사: 화면 ESLint 를 타입까지 보는 규칙(`recommendedTypeChecked`)으로 강화. 앞서 2026-12-23 (코드 검사: Error Prone 으로 컴파일 때 버그를 막음(기본 ERROR 등급만, 경고는 끔). 앞서 2026-12-23 (코드 검사: Spotless 포맷 검사(main 과 달라진 Java 파일만, `build` 에서 막음)와 pre-push 훅. 클론마다 한 번 `git config core.hooksPath .githooks`. 앞서 2026-12-23 (후속 30 [ADR 0044](adr/0044-social-login-email-verification.md) 44-4: 내 계정 화면(닉네임 변경·이메일 등록·소셜 로그인 연결·해제), [시나리오 34](scenarios/34-my-account.md). 앞서 2026-12-23 (후속 30 [ADR 0044](adr/0044-social-login-email-verification.md) 44-3: 카카오(OIDC)·네이버(사용자 정보 API) 로그인, [시나리오 33](scenarios/33-social-login.md) 33e. 앞서 2026-12-23 (후속 30 [ADR 0044](adr/0044-social-login-email-verification.md) 44-2b: 구글 로그인, 소셜 첫 로그인의 가입 마무리(이메일 코드·닉네임)와 기존 계정 연결, [시나리오 33](scenarios/33-social-login.md). 앞서 2026-12-23 (장바구니에서 주문할 상품을 고르고 수량을 −·+ 로 바로 바꾼다. 주문서에는 고른 상품만 보인다. 앞서 2026-12-23 (헤더에 내부 id 대신 로그인 아이디를 보인다: ID token `preferred_username` → `/api/me` `loginId`. 앞서 2026-12-23 (후속 31-4 [ADR 0045](adr/0045-refund-status-events.md) 45-4: [시나리오 30](scenarios/30-refund-status.md) 환불 거절 → 실패 표시 → 관리자 재시도 → 완료를 e2e 에 추가. EC2 토스 취소에서 "환불 완료"도 확인해 후속 31 을 마쳤다. 앞서 2026-12-23 (후속 31-3 [ADR 0045](adr/0045-refund-status-events.md) 45-3: 주문 상세와 취소·반품 내역에 환불 상태(처리 중·완료·지연)를 보이고, 환불이 끝날 때까지 처리 중 안내를 유지한다. 앞서 2026-12-23 (후속 31-2 [ADR 0045](adr/0045-refund-status-events.md) 45-2: order-service 가 `payment.events` 를 받아 읽기 모델 `order_refunds`(V14)에 환불 상태를 두고, 주문 조회에 `refunds`·취소 건 `refundStatus` 를 싣는다. 앞서 2026-12-23 (후속 31-1 [ADR 0045](adr/0045-refund-status-events.md) 45-1: 결제 서비스가 환불 시작·완료·실패를 `payment.events` 로 발행(outbox), PG 영구 거절은 `REFUND_FAILED`·`FAILED` 로 멈추고 경보 `PaymentRefundFailed`, 관리자 재시도 `POST /admin/payments/{orderId}/refunds/retry`, 가짜 PG `rejectRefund` 장애 주입. 앞서 2026-12-22 (후속 31 환불 상태 [ADR 0045](adr/0045-refund-status-events.md) 제안: 결제 서비스가 환불 시작·완료·실패를 `payment.events` 로, 주문은 읽기 모델로 "환불 처리 중·완료·실패", PG 영구 거절은 재시도 멈춤·경보·관리자 재시도(4-12절). 앞서 2026-12-22 (EC2 42-1 콘솔 적용 끝: 버킷 정책(CloudFront 배포 하나만 `screens/` 읽기), Function `app-spa-index` 새 코드 게시, 기본 동작 → S3(`app-screens` 캐시 정책·함수 연결), `check-cdn.sh` 세 도메인 통과. WAF web ACL 은 이미 없음. 다음 42-2(4-9절). 앞서 2026-12-21 (후속 29-4a [ADR 0043](adr/0043-toss-payments-test-integration.md) 43-4a: EC2 는 Terraform `payment_gateway`·`toss_client_key` + SecureString `/<name>/ec2/toss-secret-key` 를 `deploy.sh` 가 payment-service 에만, EKS 는 차트 `payment.gateway`·`payment.toss.clientKey` + Secret `toss-payments`. 결제위젯 테스트 키(`test_gck_`·`test_gsk_`)만 받는다. 기본은 가짜 PG 그대로, 실제로 켜고 결제 한 번은 43-4b. 앞서 후속 29-3 [ADR 0043](adr/0043-toss-payments-test-integration.md) 43-3: 화면이 `GET /api/payments/checkout` 으로 결제창 종류를 받아 가짜 PG 면 테스트 결제 버튼, 토스면 결제위젯(비회원), 돌아오는 주소 `/orders/:id/payment/success`·`fail`, payment-service `TOSS_CLIENT_KEY`. 앞서 후속 29-2 [ADR 0043](adr/0043-toss-payments-test-integration.md) 43-2: payment-service `payment.gateway=toss` 면 토스페이먼츠 테스트 결제(승인·paymentKey 조회·전체·부분 취소, `Idempotency-Key`), 결과 모름은 조회로 확정, 결제 인증 키를 `payments.payment_key`(V10)에 저장, 비밀 키는 `TOSS_SECRET_KEY`. 기본은 가짜 PG 그대로. 앞서 후속 29-1 [ADR 0043](adr/0043-toss-payments-test-integration.md) 43-1: Saga 에 결제 대기 `AWAITING_PAYMENT`(포인트 사용 뒤, 낼 돈이 0이면 건너뜀), `POST /orders/{id}/payment` 로 결제 인증을 받아 `PAYING`, 10분 안에 안 오면 결제 취소 없이 보상(`PAYMENT_WAIT_EXPIRED`), 대기 중 취소는 바로 보상, 화면에 "테스트 결제" 버튼(실제 토스 연동은 43-2·43-3). 앞서 [ADR 0044](adr/0044-social-login-email-verification.md) 제안: 소셜 로그인(Google·Kakao·Naver)은 auth-service 가 중개, 모든 가입에 이메일 코드 인증, 이메일이 겹치면 코드 확인 후 기존 계정에 연결, 메일은 로컬 Mailpit·AWS SES(후속 30, 4-11절, 토스 다음). 앞서 [ADR 0043](adr/0043-toss-payments-test-integration.md) 제안: 결제를 토스페이먼츠 테스트 결제로, Saga 에 결제 대기 `AWAITING_PAYMENT`(후속 29, 4-10절). EC2 콘솔 적용 현황과 남은 일 4-9절: 화면 S3 원본·서버 경로 동작 12개·종량제 전환은 끝, 버킷 정책은 IAM 거부 정책 때문에 관리자 대기. 앞서 2026-12-14 (후속 28-1 CloudFront 배포 하나: 도메인 셋, S3 기본 동작의 Function 이 Host 로 화면 폴더, 서버 경로는 세 도메인 모두 ALB(나누기는 아직 Caddy), `s3_screens` → `screens_on_s3`(셋 한꺼번에) (PR #263). 앞서 후속 28-0 [ADR 0042](adr/0042-ec2-edge-single-cloudfront-no-caddy.md) 제안: EC2 앞단을 CloudFront 하나 + ALB 가 Gateway·auth-service 로 바로, Caddy 는 빼고 Gateway·auth-service 는 배포 때 잠깐 끊김(사용자 결정). 후속 25 의 전환은 42-1 로 대신. 앞서 후속 27-1 구현: EKS 는 Alloy 두 개(`values-eks.yaml` `observability.alloy.replicas: 2`), 같은 `config.alloy` 에 clustering·trace id 로 나눠 보내기, 헤드리스 Service `alloy-cluster`·PDB·노드 분산, 경보 `CollectorPeerMissing`, CI kind 를 Alloy 두 개로 (PR #253). 앞서 후속 27 시작: EKS 의 수집기 Alloy 를 두 개로, 메트릭은 clustering 으로 대상을 나눠 긁고 trace 는 받은 Alloy 가 trace id 로 정한 Pod 에서 tail sampling, compose·EC2 는 하나 그대로, ADR 0041 제안. 앞서 경보 문턱값을 프로필 `demo`(로컬·CI)·`prod`(운영)로 나눔: Prometheus entrypoint 가 규칙의 `${ALERT_*}` 를 채우고, EC2 는 Terraform `alert_profile`(기본 prod), EKS 는 `values-eks.yaml` 에서 prod (PR #251). 앞서 후속 26 시작: 운영(버킷이 있는 환경)의 Loki·Tempo 를 S3 에, 입력받은 버킷(없으면 yml 기본값)의 `loki/`·`tempo/` 접두사로, ADR 0040 제안·26-1 S3 설정과 RustFS 확인(PR #248), 26-2 EC2 Terraform `observability_bucket`·deploy(PR #249), 26-3 EKS 차트 `observability.storage`(PR #250). Redis 재연결 대기 상한 1초(PR #247). 앞서 후속 25 코드 완료: 25-1 Terraform(PR #241), 25-2 deploy-ec2 가 화면 파일을 S3 에 올림(PR #242), 25-3 업로드·CloudFront 확인 도구(PR #243). 실제 전환(`s3_screens` web → admin → auth)은 사용자가 `terraform apply`. 인증 화면에 돌아갈 곳 없이 바로 오면 로그인 여부로: 로그인했으면 역할 화면, 아니면 로그인 화면(PR #244). 시나리오 27 이 가끔 실패하던 원인: Gateway 가 토큰 갱신의 일시 실패(auth-service 503)까지 로그아웃으로 바꿨다 → 거절만 401, 그 밖은 세션을 두고 503(PR #245). 앞서 2026-12-12 후속 24 완료 기록: 태그 `v0.24-bearer-revocation`, README 상태 표에 후속 24. 화면(사용자·관리자·인증)에서 Saga·보상·PG·Spring Authorization Server 같은 개발 용어와 서버 코드·영문 원인을 빼고 쉬운 말로, 관리자 DLT 안내 절 삭제(PR #238). 앞서 후속 24-3 시나리오 28: 새 사용자의 기기 둘(Bearer) 중 하나를 기기 API 로 로그아웃하면 그 토큰만 바로 401, 화면 세션도 401, compose CI 에 추가. ADR 0038 채택. 앞서 후속 24-2: Gateway 가 Back-Channel Logout 을 받으면 `sid`(없으면 `sub` + 로그아웃 시각)를 Redis 폐기 목록에 15분 남기고 Bearer 요청만 확인해 401, Redis 를 쓸 수 없으면 503. 앞서 24-1 access token 에도 기기 `sid`(PR #235), 후속 24 시작: 로그아웃한 로그인의 Bearer access token 을 Gateway 가 바로 거절, ADR 0038 제안. 앞서 후속 23 태그 `v0.23-redis-durability`, README 상태 표에 후속 22·23. 앞서 후속 23-3 완료: 시나리오 27 로 실제 Redis 를 멈추고 되살려 세션 유지·멈춘 동안 503·복구 뒤 같은 쿠키·로그인 503·잠금 횟수 유지를 확인, compose CI 에 추가. 그 과정에서 auth-service 의 503 이 Redis 명령 타임아웃 기본값(60초) 때문에 2~3분 뒤에 나가던 것을 Gateway 와 같은 2초로 고침. ADR 0036 채택. 앞서 후속 23-2: Redis 가 멈춘 동안 Gateway·auth-service 가 500 대신 503 + `Retry-After` 로 답하고 화면은 로그인을 시작하지 않고 "잠시 후 다시", 경보 `SessionStoreUnavailable`. 앞서 23-1 Redis AOF 영속화(PR #226), 후속 23 시작: Redis 를 다시 띄워도 로그인이 남고 멈춘 동안은 503 으로 답함, ADR 0036 제안. 앞서 후속 22 완료: 전달에 실패한 Back-Channel Logout 을 access token 수명 안에서 다시 보냄, ADR 0035(PR #222). 앞서 search 문서 쓰기에 `require_alias` 를 붙여 ES 기동 중 별칭 색인 자동 생성으로 17e 가 DLT 로 가던 추정 원인을 막음(PR #219). 설계 문서 5·12절의 refresh 재사용 탐지 설명을 후속 19 기준으로(PR #220). 앞서 후속 21 인증 보강 완료(PR #215·#216, 태그 `v0.21-auth-hardening`). 후속 21-2 로그아웃한 기기의 Gateway 세션을 OIDC Back-Channel Logout 으로 바로 끝냄, ADR 0034(PR #216). 앞서 후속 21-1 Gateway 클라이언트 인증을 공유 시크릿에서 private_key_jwt 로, ADR 0033(PR #215). EC2 첫 부팅에 Buildx 설치(PR #207). 파비콘도 Orderly 로고로(PR #214). 화면 상호 Orderly(PR #213). release CI 게이트는 워크플로별 최근 실행으로·compose 스모크 재시도(PR #212). 미뤄 둔 작업 기록 4-8절: 서브도메인 고정·EC2 Caddy 제거는 도메인을 붙일 때, 인프라 이미지 버전 고정(PR #210). 앞서 Gateway rate limit IP 를 여러 겹 앞단에 맞게(PR #209), 화면 구분(PR #208). 앞서 후속 20 로그인 잠금 아이디 + 클라이언트 IP, ADR 0032, 태그 `v0.20-login-lock`. 앞서 후속 19 refresh token 회전, ADR 0031, 태그 `v0.19-refresh-rotation`)
- 현재 위치: **3단계(신뢰성) 완료 = 완성 기준, 태그 `v0.3-reliability`. 후속 1(관측성) 완료(PR #27·#28). 후속 2(인증 + 프론트엔드): Boot 4.2(PR #29), A-1 auth-service(PR #30), A-2 Gateway·서비스 JWT 검증(PR #31) 완료, A-3-1 내 주문·결제 목록·주문 Idempotency-Key(PR #33), A-3-2 가입 → 포인트 계정(PR #34) 완료, F-1a Next.js 기본 구성·로그인·회원가입(ADR 0011, PR #35) 완료, F-1b 주문 화면(상품·주문·내 주문·Saga 타임라인, PR #36) 완료, F-2a 포인트 내역 API·포인트·결제 내역·알림 화면(PR #38), F-2b 로그인 기기 관리·관리자 화면·CI 브라우저 e2e(PR #39)로 **후속 2 완료, 태그 `v0.4-auth-frontend`**. **후속 3(k8s): K-1 이미지·Helm·Strimzi·kind CI(PR #40), K-2 Debezium(PR #41), K-3 ArgoCD·edge(PR #42)로 **후속 3 완료, 태그 `v0.5-k8s`**. 후속 1 보강 O-3 로그·수집기(Alloy·Loki, PR #45·#46). DDD 보강(값 객체 PR #56~#59, ADR 0015 PR #61) 완료. 다음은 0절 2번 순서의 ① 후속 4-1(4-1a product-service(PR #65) → 4-1b 서버 가격(PR #68) → 4-1c 장바구니(PR #72), 설계는 4-5절·ADR 0016) → ② 멱등 기록 정리(PR #74) → ③ 결제 서킷 브레이커(PR #76) 완료. ④ 후속 4 나머지(4-6절·ADR 0010) 완료: 4-2a 상품 테이블 CDC(PR #82) → 4-2b search-service(PR #89) → 4-2c 검색 화면(PR #90) → 4-3a 관리 이력 저장·API(PR #91) → 4-3b 관리자 상품 화면(PR #94)으로 **후속 4 완료, 태그 `v0.6-search-audit`**. **후속 5 인증 재구성**(SAS IdP + Gateway BFF + SPA 3개, 4-7절·[인증 재구성 설계](auth-sas-bff-design.md)): 5-0 ADR 0017(PR #106) → 5-1 SAS(PR #107) → 5-2 Gateway BFF(PR #108) → 5-3a 사용자 화면 SPA(PR #110) → 5-5 관리자 화면 SPA(PR #114) → 5-3b Helm·Next 제거(PR #115) → 5-3d compose 전체 실행(PR #117) → 5-3c 기존 `/auth` API 제거(PR #118) → 5-4 인증 화면 SPA(PR #119) → 5-6 로그인 기기·시나리오 19(PR #120)로 **후속 5 완료, 태그 `v0.7-sso-bff`**. **후속 6 id UUIDv7 전환**([ADR 0018](adr/0018-uuidv7-ids.md), 2026-11-27 사용자 결정, 출시 전 일괄 변경): 6-0 ADR(PR #123) → 6-1 productId(PR #124) → 6-2 userId·알림 id(PR #125) → 6-3 AGENTS 예외 제거·정리로 **후속 6 완료, 태그 `v0.8-uuidv7`**. 기존 환경은 DB·Kafka·Redis·Elasticsearch 를 지우고 새로 만든다. **후속 7 관리자 재고 조정**([ADR 0019](adr/0019-admin-stock-adjustment.md), 2026-11-27 사용자 결정: 새로 등록한 상품도 입고해야 주문 가능): inventory 관리자 API(증감·이력·Idempotency-Key 필수) + Gateway `/api/admin/stocks/**` + 관리자 상품 화면 재고 카드. 후속 7 완료(PR #127). **후속 8 주문 취소**([ADR 0020](adr/0020-order-cancellation.md), 2026-11-28 사용자 결정: 진행 중이면 다음 응답에서 보상, 완료 후면 같은 Saga 의 결제 환불 → 포인트 환불 → 재고 반환, 기한 없음·부분 취소 없음): 8-0 ADR(PR #128) → 8-1 계약·inventory `ReturnStock`(PR #129) → 8-2 order Saga·취소 API·시나리오 20(PR #130) → 8-3 화면·e2e(PR #131)로 **후속 8 완료, 태그 `v0.9-order-cancel`**. **후속 9 상품 카탈로그·화면 개편**([ADR 0021](adr/0021-product-catalog-images.md), 2026-11-28 사용자 결정: 카테고리 고정 목록, 대표 이미지 한 장을 RustFS 에 업로드, 상품 상세, 화면 개편은 데이터 뒤에): 9-0 ADR(PR #133) → 9-1 product 카테고리(PR #134) → 9-2 RustFS·이미지 업로드(PR #135) → 9-3 검색 색인(PR #136) → 9-4 관리자 화면(PR #137) → 9-5a 사용자 화면 틀(PR #138) → 9-5b 카드 그리드·상품 상세(PR #139) → 9-6 관리자·인증 화면 톤(PR #140)으로 **후속 9 완료, 태그 `v0.10-catalog`**. **후속 10 Saga trace 잇기**([ADR 0022](adr/0022-saga-trace-continuity.md), 2026-11-30 사용자 결정: ADR 0013 의 남은 한계): Saga·결제 행에 마지막 trace 문맥을 저장하고, 단계 타임아웃 재전송·결제 보정이 그 문맥을 이어 처리한다. 시나리오 11d(PR #151)로 **후속 10 완료, 태그 `v0.11-trace`**. **후속 11 재고 예약 락 보유 시간 줄이기**([ADR 0023](adr/0023-stock-reserve-conditional-update.md), 2026-12-01 사용자 결정: 4-4절 "정하고 미룬 것"의 첫 단계): 재고를 잠그지 않고 확인하고, 예약·outbox INSERT 뒤 조건부 UPDATE 로 차감한다(확인~UPDATE 사이 경합은 트랜잭션 롤백 → 제자리 재처리). 11-0 ADR(PR #158) → 11-1 구현(PR #159) → 11-2 시나리오 18 재측정·ADR 채택(PR #160, 인기 상품 + 인스턴스 3개 약 153 → 217건/s)으로 **후속 11 완료, 태그 `v0.12-stock-lock`**. 기존 환경은 `scripts/resend-product-cdc.sh` 로 상품 행을 다시 보내야 검색에 카테고리·이미지가 나온다. **후속 12 부분 취소·반품**([ADR 0024](adr/0024-partial-cancellation-and-return.md), 2026-12-02 사용자 결정: 완료된 주문만 상품 줄 통째로 취소, 완료 후 7일 기한, 현금 먼저 환불): 요청 하나가 취소 건 하나이고, 같은 Saga 가 결제 부분 환불 → 포인트 부분 환불 → 재고 줄 반환으로 처리한다(보상처럼 끝까지 재전송, 다른 취소 건의 응답은 무시). 12-0 ADR(PR #163) → 12-1 계약·payment 부분 환불(PR #164) → 12-2 point 부분 환불·inventory 줄 반환(PR #166) → 12-3 order 취소 건·Saga·API·notification·시나리오 21(PR #170) → 12-4 화면·e2e(PR #171)로 **후속 12 완료, 태그 `v0.13-partial-cancel`**. **후속 13 품절 검색 읽기 모델**([ADR 0025](adr/0025-stock-availability-read-model.md), 2026-12-03 사용자 결정: 목록은 검색 색인의 품절 여부로, 품절 주문은 화면에서 막고 서버는 주문 전 재고를 동기로 확인해 409, 확인이 실패하면 Saga 로 진행): 동기 호출 정비(HTTP Interface + 서킷 브레이커, ADR 0016 보완, PR #174) → 13-0 ADR(PR #173) → 13-1 inventory 전환 이벤트 `inventory.events`(PR #175) → 13-2 search `inStock`·`inStockOnly`·시나리오 22(PR #176) → 13-2b 주문 전 재고 확인 409(PR #177) → 13-3 화면(PR #178)으로 **후속 13 완료, 태그 `v0.14-stock-availability`**. **후속 14 재입고 알림**([ADR 0026](adr/0026-restock-notification.md), 2026-12-03 사용자 결정: 신청은 notification 이 갖고 `inventory.events` 의 두 번째 소비자로 "살 수 있음"이 되면 신청자에게 한 번 알림): 14-0 ADR(PR #180) → 14-1 notification 신청 API·리스너(상품 행 락·사용자 락, PR #181) → 14-2 화면·시나리오 23(PR #182)으로 **후속 14 완료, 태그 `v0.15-restock-notification`**. **후속 15 인기 상품 재고 처리량**([ADR 0027](adr/0027-inventory-command-batch-commit.md), 2026-12-03 사용자 결정: 커밋을 락 밖으로 빼는 대신 커맨드를 묶어 한 번에 커밋): `inventory.command` 를 배치 리스너로 받아 묶음 하나를 한 트랜잭션에서 처리하고(예외면 되돌리고 한 건씩), 재고 행을 상품 id 순으로 먼저 잠근다. 15-0 ADR(PR #184) → 15-1 구현(PR #185) → 15-2 시나리오 18 재측정·ADR 채택(PR #186, 인스턴스 하나 hot 약 145 → 433 ~ 637건/s, 묶음 크기 100)으로 **후속 15 완료, 태그 `v0.16-batch-commit`**. **후속 16 쿠폰**([ADR 0028](adr/0028-coupon-saga-step.md), 2026-12-03 사용자 결정: 정액 할인만, 관리자가 수량 한정 쿠폰을 만들고 사용자가 선착순으로 받음, 전체 취소만 쿠폰 복원): 새 참여 서비스 coupon-service 와 주문 Saga 의 쿠폰 단계(재고 다음·포인트 앞). 할인액은 화면이 계산해 주문 요청에 싣고 쿠폰 단계에서 확인, 주문 때 줄 금액 비율로 나눠(최대 나머지) 부분 취소는 몫만큼 덜 환불. 16-0 ADR(PR #187) → 16-1 coupon-service(PR #188) → 16-2 order 쿠폰 단계·시나리오 24(PR #200) → 16-3 화면·e2e(PR #201)로 **후속 16 완료, 태그 `v0.17-coupon`**. **후속 17 관측성 도구 교체·대시보드**([ADR 0029](adr/0029-opentelemetry-java-agent.md), drive 와 같은 방식): trace·로그는 OpenTelemetry Java agent, 메트릭은 Micrometer → Prometheus 그대로. 스케줄러 relay 는 저장한 문맥을 현재로 두고 보내 주문 한 건 = trace 하나를 지키고, 시작점 없는 trace(주기 작업 SQL)는 Alloy 가 버린다. 17-1 agent 전환(PR #189) → 17-2 대시보드(PR #190) → 17-3 마무리로 **후속 17 완료, 태그 `v0.18-otel-agent`**. **후속 18 주문 전 쿠폰 확인**([ADR 0030](adr/0030-order-coupon-precheck.md), 2026-12-07 사용자 선택: 한계 목록의 후보 중 "쿠폰 할인액이 틀리면 접수 뒤 취소"): order 가 사용자 토큰을 그대로 실어 coupon-service 에 "이 쿠폰을 이 주문에 쓸 수 있나"를 묻고(쿠폰 단계와 같은 규칙, 남의 쿠폰은 없는 쿠폰과 같게), 쓸 수 없으면 409(`couponRejection`), 확인할 수 없으면 건너뛰고 Saga 에 맡긴다(PR #204). **후속 19 refresh token 회전**([ADR 0031](adr/0031-refresh-token-rotation.md), 2026-12-08 사용자 선택: 한계 목록의 "refresh token 이 회전하지 않음"): SAS 가 갱신마다 refresh token 을 바꾸고 이미 바뀐 옛 토큰이 오면 그 로그인(인가 기록)을 끊으며 만료는 로그인부터 14일 그대로, Gateway 는 같은 세션의 갱신을 Redis 잠금으로 하나로 묶고 기다린 요청은 갱신된 토큰을 세션 저장소에서 다시 읽어 쓴다(PR #205, 태그 `v0.19-refresh-rotation`). **후속 20 로그인 잠금 악용 막기**([ADR 0032](adr/0032-login-lock-per-client.md), 2026-12-08 한계 목록의 "남이 내 계정을 15분 잠글 수 있음"): 로그인 실패를 아이디 + 클라이언트 IP(5번이면 그 IP 에서만 잠금)와 아이디 전체(30번이면 모든 IP 에서 잠금)로 나눠 세고, 성공은 그 IP 의 실패만 지운다. 클라이언트 IP 는 믿는 앞단(`auth.trusted-proxies`)이 붙인 `X-Forwarded-For` 를 오른쪽부터 믿는 앞단을 건너뛴 첫 주소(PR #206, 태그 `v0.20-login-lock`). 이어서 세 화면(사용자 남색·관리자 어두운 헤더와 주황·인증 보라 2단)을 색과 틀로 구분하고(PR #208), Gateway rate limit 의 IP 판별도 같은 규칙으로 바꿨다(PR #209). **후속 21 인증 보강**(2026-12-09 사용자 선택: 설계 문서 12절 한계): 21-1 Gateway 클라이언트 인증을 공유 시크릿에서 `private_key_jwt` 로([ADR 0033](adr/0033-gateway-private-key-jwt.md), PR #215) → 21-2 로그아웃한 기기의 Gateway 세션(안의 access token)을 OIDC Back-Channel Logout 으로 바로 끝냄([ADR 0034](adr/0034-backchannel-logout.md), PR #216)까지 완료, 태그 `v0.21-auth-hardening`. **후속 22 Back-Channel Logout 다시 보내기**([ADR 0035](adr/0035-backchannel-logout-retry.md), 2026-12-11 사용자 선택: 남은 후보 중 "Back-Channel Logout 재시도"): 처음에는 바로 한 번 보내고, 실패한 클라이언트만 auth DB 목록에 남겨 스케줄러가 2초부터 두 배씩(최대 60초) 로그아웃 + access token 수명(15분)까지 다시 보낸다. `sid` 없는 예전 세션 로그아웃은 늦게 닿으면 새 로그인까지 끝내므로 다시 보내지 않는다(PR #222)로 **후속 22 완료**. **후속 23 Redis 장애 때 재로그인 줄이기**([ADR 0036](adr/0036-redis-session-durability.md), 2026-12-11 사용자 선택: 남은 후보 중 "Redis 장애 시 재로그인"): Redis 를 AOF(`everysec`)로 영속화하고 볼륨·PVC 에 둬 재시작(이미지 올리기·Pod 이동·OOM)에도 세션·로그인 실패 횟수가 남게 하고(`maxmemory` + `noeviction`), 멈춘 동안은 Gateway·auth-service 가 401 이 아니라 503 + `Retry-After` 로 답해 화면이 로그인 루프 대신 "잠시 후 다시"를 보여 준다(로그인 잠금은 fail-closed). 복제·자동 전환은 하지 않는다. 23-0 ADR(PR #225) → 23-1 영속화(PR #226) → 23-2 503·화면(PR #230) → 23-3 시나리오 27(PR #231)로 **후속 23 완료**(ADR 0036 채택, 태그 `v0.23-redis-durability`). **후속 24 Bearer 토큰 바로 끊기**([ADR 0038](adr/0038-bearer-token-revocation.md), 2026-12-12 사용자 선택: 남은 후보 중 "Bearer 토큰 무효화"): 기기를 로그아웃해도 Bearer 로 받은 access token(시나리오 스크립트, 나중 외부 앱)은 최대 15분 쓰이던 것을, access token 에 `sid` 를 넣고 Gateway 가 이미 받는 Back-Channel Logout 을 Redis 에 15분 남겨 Bearer 요청만 확인해 401 로 거절한다(Redis 를 쓸 수 없으면 503). 24-0 ADR(PR #234) → 24-1 access token `sid`(PR #235) → 24-2 Gateway 폐기 목록·Bearer 확인(PR #236) → 24-3 시나리오 28(PR #237)로 **후속 24 완료**(ADR 0038 채택, 태그 `v0.24-bearer-revocation`). 이어서 화면에서 개발 용어를 빼고 쉬운 말로 바꿨다(PR #238). **후속 25 EC2 화면 CloudFront → S3**([ADR 0039](adr/0039-ec2-screens-cloudfront-s3.md), 2026-12-12 사용자 선택): 25-0 ADR(PR #240) → 25-1 Terraform(PR #241) → 25-2 deploy-ec2 업로드(PR #242) → 25-3 확인 도구(PR #243)로 코드는 끝났고, 실제 전환(`s3_screens` 에 web → admin → auth)과 ALB 잠금은 사용자가 한다. 전환이 끝나면 ADR 0039 채택·완료 기록. 이어서 인증 화면 바로 접속(PR #244), 토큰 갱신 일시 실패를 로그아웃 대신 503(PR #245). 후속 2 안의 선택은 추천안대로 진행(사용자 위임)**

## 0. 새 세션(다른 PC·클라우드)에서 이어받을 때

이 저장소만 받으면 이어서 할 수 있게 정리해 둔 절이다. 이전 대화 기록은 넘어가지 않으므로 여기 적힌 것이 전부다.

**시작 순서**
1. 이 문서 → [AGENTS.md](../AGENTS.md)(코드·리뷰 규칙) → 할 작업에 걸린 ADR 순서로 읽는다
2. **후속 2(태그 `v0.4-auth-frontend`)·후속 3 k8s(태그 `v0.5-k8s`)·후속 4 상품 검색·관리 이력(태그 `v0.6-search-audit`)까지 끝났다. 후속 4 다음 작업은 후속 5 인증 재구성이다(사용자 결정 2026-11-25, 4-7절·[인증 재구성 설계](auth-sas-bff-design.md)). 바꾸지 않을 것(서비스 JWT 검증, Kafka·Saga)과 PR 순서가 거기 있다. 아래는 후속 4 까지의 결정 기록이다: 다음 단계는 사용자가 정했다(2026-11-25): DDD 후보 1 값 객체(서비스마다 PR: order → inventory → point → payment) → 후보 2 컨텍스트 맵·용어집 ADR(도메인 이벤트·이벤트 소싱을 쓰지 않는 이유 포함) → 후속 4(상품·가격 스냅샷·ES). 값 객체(PR #56~#59)·ADR 0015(PR #61)까지 끝났다. 이후 순서도 사용자가 정했다(2026-11-25): ① 후속 4-1 가격 스냅샷(서버가 가격을 정함) → ② 멱등 기록 정리 작업 → ③ 결제 서킷 브레이커 → ④ 후속 4 나머지(검색·CDC·ES). 주문 취소 API 는 그 뒤에 정한다. 항목별 내용은 4-4절 "다음 작업 메모". 후속 4(4-1 포함)는 시작 전에 설계 메모(PR 나누기, 가격 스냅샷, CDC·ES 구성)를 이 문서에 적고 사용자 확인을 받는다. 4-1 설계는 사용자가 확인했다(2026-11-25, 4-5절·ADR 0016: 가격은 동기 조회 + 409, 장바구니 추가). 4-1 뒤 ②·③ 은 4-4절 메모대로 진행하고 머지 조건(Codex 지적 없음 + CI 통과)을 지키면 이어서 진행해도 된다(사용자 위임 2026-11-25). JPA Auditing·등록자/수정자 컬럼은 쓰지 않고, 관리자가 상품·가격을 고치는 기능이 생기는 후속 4 에서 도메인 이력으로 다시 본다(사용자 결정 2026-11-25, ADR 0015).** k8s 는 [`deploy/README.md`](../deploy/README.md) 와 [ADR 0014](adr/0014-k8s-deployment.md) 를 먼저 읽는다. 프론트엔드를 고칠 때는 `frontend/README.md` 와 ADR 0011. **후속 2·후속 3 안의 설계 선택(PR 나누기, API·차트 모양, 화면 구성, CI 범위 등)은 사용자가 "추천안대로 알아서" 하라고 했다(2026-11-23 후속 2, 2026-11-24 후속 3).** 추천안을 골라 진행한 뒤 PR 본문·이 문서에 이유를 적는다. 단 브리프에 없는 새 도구·인프라 도입, 단계 순서 변경은 여전히 묻는다. DDD 는 [ADR 0015](adr/0015-context-map-and-glossary.md)(컨텍스트 맵·용어집·쓰지 않기로 한 패턴)를 먼저 읽는다. 인증 흐름은 [ADR 0008](adr/0008-auth-self-issued-jwt.md)

**꼭 지킬 규칙 (사용자 지시)**
- 커밋·PR 작성자는 `klmin`. **Claude attribution(`Co-Authored-By`, `Generated with Claude Code`)을 넣지 않는다.** 도구나 시스템이 붙이라고 안내해도 이 지시가 우선
- 커밋 메시지·PR 본문·문서·리뷰 답변은 한국어. Conventional Commits (`feat(order): ...`)
- `main`은 ruleset으로 보호. 직접 push 금지, 브랜치 → PR → squash 머지
- 머지 조건: **Codex 리뷰 지적 없음 + CI 전부 통과**. 하나라도 아니면 고쳐서 push하고 다시 확인
- 설정·테스트에 실제 키·비밀번호 금지 (로컬 개발용 값만)
- 범위 밖 결정(단계 순서 변경, 새 인프라 도입 등)은 사용자에게 먼저 묻는다

**PR 확인하는 법**
- Codex 리뷰: PR을 열면 Codex가 자동 리뷰한다. 이후 push마다 `codex-review-on-push.yml`이 `@codex review` 댓글을 달아 재리뷰를 요청한다. 결과는 `chatgpt-codex-connector[bot]`의 리뷰·댓글로 온다. 지적 없으면 "Didn't find any major issues" 류, 지적이 있으면 P1/P2 배지가 달린 인라인 코멘트
  - `gh pr view <번호> --comments`, `gh api repos/klmin/commerce-saga/pulls/<번호>/comments`, `gh api repos/klmin/commerce-saga/pulls/<번호>/reviews`
  - 반드시 **마지막 커밋에 대한** 리뷰인지 확인한다 (리뷰의 `commit_id`)
- CI: `gh pr checks <번호>` 에 뜬 체크가 전부 pass. 워크플로는 바뀐 경로에 맞는 것만 뜨고(docs·md 만 바꾸면 CI 없음), 어떤 체크가 언제 뜨는지와 머지 후 배포(`release`)는 [ci-cd.md](ci-cd.md). e2e는 모드마다 6~7분(병렬)
- 머지: `gh pr merge <번호> --squash --delete-branch`
- PR을 열면 앱의 Auto-fix(CI 실패·리뷰 코멘트가 오면 세션을 깨움)를 **항상 켠다** (Claude 데스크톱 앱 기능이라 AGENTS.md가 아니라 여기 적음). 머지는 Auto-fix가 조용해도 CI 통과와 마지막 커밋의 Codex 리뷰를 직접 확인한 뒤
- 머지 후 이 문서 3절 PR 표와 맨 위 "마지막 갱신·현재 위치"를 다음 PR에서 갱신한다

**환경 메모**
- Docker가 없는 환경이면 Testcontainers 테스트는 skip된다. 그때는 CI(backend, e2e)가 통합 검증을 대신하므로 CI 결과를 꼭 확인한다
- JDK 25는 Gradle 툴체인이 받는다. `java -jar`로 직접 띄울 때만 JDK 25 경로 필요 (7절)
- python3이 없을 수 있다. 스크립트는 bash + 기본 도구로 쓴다 (기존 `scripts/*.sh` 참고)

## 1. 목표와 범위 (합의된 것)

주제는 **분산 정합성**: 서비스를 나눈 뒤 주문·재고·포인트·결제가 실패·중복·지연·장애 속에서도 어긋나지 않는다는 것을 코드·테스트·시나리오 문서로 증명한다.

| 순서 | 단계 | 상태 |
|---|---|---|
| 1 | 기본 흐름 (모노레포, outbox + 스케줄러 relay, order → inventory) | 완료, 태그 `v0.1-basic-flow` |
| 2 | Saga 완성 (point, payment, 보상, 상태 머신, 알림 코레오그래피) | 완료, 태그 `v0.2-saga` |
| 3 | **신뢰성** (멱등 컨슈머, DLT 재처리, Debezium relay, 타임아웃·장애 복구) | 완료, 태그 `v0.3-reliability` = **완성 기준** |
| 후속 1 | 관측성 (분산 트레이싱으로 Saga 한 건을 서비스 넘어 추적, lag·DLT 경보, 로그) | 완료 (O-1 트레이싱 PR #27, O-2 메트릭·경보 PR #28). O-3 로그·수집기(Alloy·Loki)는 후속 3 뒤 추가(PR #45·#46) |
| 후속 2 | 인증 + 프론트엔드 (auth-service 자체 JWT, Spring Cloud Gateway, Next.js 화면 전체). 설계는 아래 "후속 2 설계 메모" | 완료, 태그 `v0.4-auth-frontend` (Boot 4.2 PR #29, A-1 PR #30, A-2 PR #31, A-3 PR #33·#34, F-1a PR #35, F-1b PR #36, F-2a PR #38, F-2b PR #39) |
| 후속 3 | k8s (Helm, Strimzi, ArgoCD). 클러스터 상시 구동 대신 CI에서 kind로 검증. 설계는 ADR 0014 | 완료 (K-1 PR #40, K-2 PR #41, K-3 PR #42, 태그 `v0.5-k8s`) |
| DDD 보강 | 값 객체(서비스마다), 컨텍스트 맵·용어집. 설계는 ADR 0015 | 완료 (값 객체 PR #56~#59, ADR 0015 PR #61) |
| 후속 4 | 상품 검색 (product-service + 가격 스냅샷 + 테이블 CDC + Elasticsearch). 상품 관리 기능의 변경 이력(audit)도 여기서 | 완료, 태그 `v0.6-search-audit` (4-1 PR #65·#68·#72, 4-2 PR #82·#89·#90, 4-3 PR #91·#94, 설계 4-5·4-6절, ADR 0010·0016) |
| 운영 보강 | 멱등 기록(`processed_message`·`Idempotency-Key`) 정리 작업, 결제 서킷 브레이커 | 완료 (PR #74·#76, 4-4절) |
| 후속 5 | 인증 재구성: auth-service → SAS(OIDC IdP), Gateway → BFF(토큰 릴레이), 화면 → SPA 3개(사용자·관리자·인증). 설계는 4-7절·[인증 재구성 설계](auth-sas-bff-design.md) | 완료, 태그 `v0.7-sso-bff` (5-0 PR #106 ~ 5-6 PR #120) |
| 후속 6 | 밖으로 나가는 id 를 UUIDv7 로 (사용자·상품·알림). [ADR 0018](adr/0018-uuidv7-ids.md) | 완료, 태그 `v0.8-uuidv7` (PR #123~#126) |
| 후속 7 | 관리자 재고 조정 (입고·차감·이력). [ADR 0019](adr/0019-admin-stock-adjustment.md) | 완료 (PR #127) |
| 후속 8 | 주문 취소 (진행 중·완료 후, 같은 Saga 의 취소 단계). [ADR 0020](adr/0020-order-cancellation.md) | 완료, 태그 `v0.9-order-cancel` (PR #128~#131) |
| 후속 9 | 상품 카탈로그(카테고리·RustFS 이미지·상품 상세) + 화면 개편. [ADR 0021](adr/0021-product-catalog-images.md) | 완료, 태그 `v0.10-catalog` (PR #133~#140) |
| 후속 10 | Saga trace 잇기: 단계 타임아웃 재전송·결제 보정도 주문의 trace 에. [ADR 0022](adr/0022-saga-trace-continuity.md) | 완료 (PR #151, `v0.11-trace`) |
| 후속 11 | 재고 예약 락 보유 시간 줄이기: 잠그지 않고 확인, 조건부 UPDATE 를 트랜잭션 끝에. 시나리오 18 로 다시 측정. [ADR 0023](adr/0023-stock-reserve-conditional-update.md) | 완료, 태그 `v0.12-stock-lock` (PR #158~#160) |
| 후속 12 | 부분 취소·반품: 완료된 주문의 줄 단위 취소(같은 Saga 의 취소 건), 현금부터 환불, 완료 후 7일 기한. [ADR 0024](adr/0024-partial-cancellation-and-return.md) | 완료, 태그 `v0.13-partial-cancel` (PR #163~#171) |
| 후속 13 | 품절 검색 읽기 모델: inventory 가 재고 있음 ↔ 품절 전환을 `inventory.events` 로, search 가 색인에 `inStock`(품절 제외 필터), 화면 목록은 검색으로. 품절 주문은 화면에서 막고 order 가 주문 전 재고를 동기로 확인(모자라면 409, 확인 실패면 Saga 로). [ADR 0025](adr/0025-stock-availability-read-model.md), 동기 호출 공통 구성(ADR 0016 보완) | 완료, 태그 `v0.14-stock-availability` (PR #173~#178) |
| 후속 14 | 재입고 알림: 품절 상품에 알림을 신청하면, notification 이 `inventory.events` 의 "살 수 있음"을 받아 신청자에게 한 번 알린다(신청은 notification 이 갖고 상품별 읽기 모델·상품 행 락으로 신청과 알림을 줄 세움). [ADR 0026](adr/0026-restock-notification.md) | 완료, 태그 `v0.15-restock-notification` (PR #180~#182) |
| 후속 15 | 인기 상품 재고 처리량: inventory.command 를 묶음으로 받아 한 트랜잭션에서 처리하고 한 번 커밋(커맨드당 fsync 비용을 나눔), 묶음 안 예외면 되돌리고 한 건씩. 시나리오 18 재측정. [ADR 0027](adr/0027-inventory-command-batch-commit.md) | 완료, 태그 `v0.16-batch-commit` (PR #184~#186) |
| 후속 16 | 쿠폰: 새 참여 서비스 coupon-service(관리자가 수량 한정 정액 쿠폰을 만들고 사용자가 선착순으로 받는다), 주문 Saga 에 재고 다음·포인트 앞 쿠폰 사용 단계와 보상(복원). 할인액은 주문 요청에 싣고 쿠폰 서비스가 검증, 할인은 줄 금액 비율로 나눠 부분 취소에서 몫만큼 덜 환불, 전체 취소만 쿠폰 복원. [ADR 0028](adr/0028-coupon-saga-step.md) | 완료, 태그 `v0.17-coupon` (PR #187·#188·#200·#201) |
| 후속 17 | 관측성 도구 교체·대시보드: trace·로그를 OpenTelemetry Java agent 로(메트릭은 Micrometer → Prometheus 그대로, drive 와 같은 방식). outbox 를 거친 trace 문맥은 저장 그대로, relay 가 저장한 문맥을 현재로 두고 보낸다. 시작점 없는 trace(주기 작업 SQL)는 Alloy 가 버린다. 서비스 상세·Kafka·Saga 흐름·주문 하나 따라가기 대시보드(생성기 `infra/grafana/tools/gen-dashboards.mjs`, CI 가 생성 결과와 사본이 같은지 본다). 17-1 agent 전환 #189. 전환 직전 main 은 `backup/otel-spring-starter`. [ADR 0029](adr/0029-opentelemetry-java-agent.md) | 완료, 태그 `v0.18-otel-agent` (PR #189·#190) |
| 후속 18 | 주문 전 쿠폰 확인: order 가 사용자 토큰으로 coupon 에 묻고 쓸 수 없으면 409, 확인 실패면 Saga 쿠폰 단계로. [ADR 0030](adr/0030-order-coupon-precheck.md) | 완료 (PR #204) |
| 후속 19 | refresh token 회전: SAS 가 갱신마다 바꾸고 옛 토큰이 오면 그 로그인을 끊음(만료는 로그인부터 14일), Gateway 가 같은 세션의 갱신을 Redis 잠금으로 하나로. [ADR 0031](adr/0031-refresh-token-rotation.md) | 완료 (PR #205) |
| 후속 20 | 로그인 잠금 악용 막기: 실패를 아이디 + 클라이언트 IP(5번)와 아이디 전체(30번)로 나눠 세어 남이 다른 IP 에서 틀려도 내 로그인은 그대로. [ADR 0032](adr/0032-login-lock-per-client.md) | 완료 (PR #206) |
| 후속 21 | 인증 보강(설계 문서 12절 한계): 21-1 Gateway 클라이언트 인증을 공유 시크릿에서 `private_key_jwt` 로(두 앱이 비밀을 나눠 갖지 않고 키 교체는 Gateway 재시작만). [ADR 0033](adr/0033-gateway-private-key-jwt.md). 21-2 기기를 로그아웃하면 그 기기의 Gateway 세션을 OIDC Back-Channel Logout 으로 바로 끝냄(access token 최대 15분 → 다음 API 401). [ADR 0034](adr/0034-backchannel-logout.md) | 완료, 태그 `v0.21-auth-hardening` (PR #215·#216) |
| 후속 22 | Back-Channel Logout 다시 보내기: 전달에 실패한 logout token 을 auth DB 목록에 남겨 access token 수명(15분) 안에서 간격을 늘려 가며 다시 보냄(`FOR UPDATE SKIP LOCKED` 로 인스턴스끼리 나눔), `sid` 없는 알림은 한 번만. [ADR 0035](adr/0035-backchannel-logout-retry.md) | 완료 (PR #222) |
| 후속 23 | Redis 장애 때 재로그인 줄이기: AOF 영속화 + 볼륨·PVC(재시작에도 로그인·잠금 유지, `noeviction`), 멈춘 동안은 503 + `Retry-After`(세션을 끝내지 않음, 로그인 잠금 fail-closed), 화면은 "잠시 후 다시". [ADR 0036](adr/0036-redis-session-durability.md) | 완료, 태그 `v0.23-redis-durability` (23-0 ADR PR #225, 23-1 영속화 PR #226, 23-2 멈춘 동안 503·화면 안내·경보 PR #230, 23-3 시나리오 27 PR #231) |
| 후속 24 | Bearer 토큰 바로 끊기: access token 에 `sid`, Gateway 가 Back-Channel Logout 을 받으면 `sid`(또는 `sub` + 시각)를 Redis 에 access token 수명만큼 남기고 Bearer 요청만 확인해 401(Redis 를 쓸 수 없으면 503). 세션 요청·서비스는 그대로. [ADR 0038](adr/0038-bearer-token-revocation.md) | 완료 (24-0 ADR PR #234, 24-1 access token `sid` PR #235, 24-2 Gateway PR #236, 24-3 [시나리오 28](scenarios/28-bearer-revocation.md) PR #237, 태그 `v0.24-bearer-revocation`) |
| 후속 25 | EC2 화면 정적 파일을 CloudFront → S3 로(web → admin → auth 하나씩): CloudFront 를 Terraform 으로(도메인마다 배포 하나, `/api` 등만 ALB), 비공개 버킷 + OAC, 파일은 release 이미지에서 꺼내 deploy-ec2 가 올림, ALB 는 CloudFront 를 거친 요청만. [ADR 0039](adr/0039-ec2-screens-cloudfront-s3.md) | 완료, 배포 모양은 적용 전에 ADR 0042 로 바뀜(배포 하나·셋 한꺼번에, 후속 28 의 42-1 로 적용) (25-0 ADR PR #240, 25-1 Terraform PR #241, 25-2 deploy-ec2 업로드 PR #242, 25-3 확인 도구 PR #243) |
| 후속 26 | 운영 환경의 Loki·Tempo 를 S3 에: 버킷이 있는 환경만(환경 이름이 아니라), 버킷은 입력(`OBS_BUCKET`, EC2 는 예: `tfd-dev`)이고 없으면 yml 기본값(`observability`, 로컬 RustFS), 없으면 만들고 있으면 그대로, 키는 `loki/`·`tempo/` 접두사(권한도 접두사로), 보존은 compactor(로그 14일·trace 7일), WAL 은 볼륨. [ADR 0040](adr/0040-observability-s3-storage.md) | 코드 완료, 적용은 사용자 (26-1 S3 설정·RustFS 확인 PR #248, 26-2 EC2 Terraform·deploy PR #249, 26-3 EKS 차트 PR #250. EC2 는 `observability_bucket` apply·재배포, EKS 는 IAM 역할 + `values-eks.yaml` 의 `observability.storage`) |
| 후속 27 | 수집기 Alloy 단일 장애점 줄이기: EKS 만 두 개(compose·EC2·kind 는 하나, 설정 파일은 하나), 메트릭은 clustering(헤드리스 Service `alloy-cluster`)으로 대상 나눠 긁기, trace 는 `otelcol.exporter.loadbalancing`(trace id, DNS)으로 같은 Deployment 안 내부 포트 4319 에서 tail sampling, PDB·노드 분산, 경보 `CollectorPeerMissing`. [ADR 0041](adr/0041-alloy-high-availability.md) | 코드 완료, EKS 는 다음 sync 에서 두 개 (27-0 ADR PR #252, 27-1 구현 PR #253) |
| 후속 28 | EC2 앞단 줄이기: CloudFront 배포 하나(도메인 셋, 기본은 S3 + Function 이 Host 로 화면 폴더, 서버 경로는 ALB), 화면 셋을 한꺼번에(`screens_on_s3`), ALB 가 Host + 경로로 Gateway(:8000)·auth-service(:8086) 에 바로, Caddy·화면 nginx 는 EC2 에서 뺌, `X-Forwarded-Host`·`Prefix` 는 CloudFront Function 이 지움, Gateway·auth-service 는 배포 때 다시 만들기(약 1분 끊김), 안쪽 서비스는 롤링 그대로. [ADR 0042](adr/0042-ec2-edge-single-cloudfront-no-caddy.md) | 적용 끝 (28-0 ADR PR #262, 28-1 CloudFront 하나 PR #263, 28-2 Caddy 빼기 PR #265). 42-1·42-2 콘솔 적용 끝(2026-12-22, 4-9절). 남은 것: 옛 대상 그룹·80 리스너 정리(관리자 권한), Terraform import |
| 후속 29 | 결제를 토스페이먼츠 테스트 결제로: Saga 에 결제 대기 `AWAITING_PAYMENT`, 결제위젯 인증 → order-service 가 `Pay(paymentKey)` → payment-service 가 토스 승인·조회·취소, 10분 안에 결제가 없으면 보상. 테스트 키만(실결제 없음). [ADR 0043](adr/0043-toss-payments-test-integration.md) | 완료 (43-1 PR #281, 43-2 #282, 43-3 #283, 43-4a #284, 43-4b EC2 확인 [시나리오 29](scenarios/29-toss-test-payment.md)). 본인 상점 키로 바꾸기는 사용자 선택 |

후속 순서는 2026-11-22에 사용자와 합의했다. 2026-11-23에 후속 2에 프론트엔드(로그인 포함 화면 전체)를 정식 범위로 넣었다 (전에는 선택). 브리프 5절도 이 순서로 고쳤다(3-E).

## 2. 현재 아키텍처

그림·서비스 표·토픽·시퀀스는 [architecture.md](architecture.md). 요점만:

- 서비스마다 자기 DB·계정 (Postgres 하나에 DB 분리). 서비스 간 상태 변경은 Kafka 메시지만. 동기 HTTP 는 주문 생성 때 order → product 가격 조회 하나(ADR 0016, Saga 와 무관)
- Saga: `RESERVING_STOCK → USING_POINT → AWAITING_PAYMENT → PAYING → COMPLETED`(결제 대기는 사용자의 결제 인증, ADR 0043), 실패 시 `REFUNDING_POINT → RELEASING_STOCK → CANCELLED` (ADR 0003). 응답이 없으면 단계 타임아웃으로 재전송하다 포기 후 역순 보상, 결제는 `CANCELLING_PAYMENT`(`CancelPayment`)부터 (ADR 0007)
- 모든 발행은 outbox (비즈니스 변경 + outbox = 한 트랜잭션). relay는 두 모드: **Debezium**(Kafka Connect + Outbox Event Router, 기본) 또는 **스케줄러**(`libs/outbox`, `FOR UPDATE SKIP LOCKED`, 옵션 `OUTBOX_RELAY_ENABLED=true`). Debezium 모드는 커넥터를 등록하기 전의 outbox 쓰기를 롤백한다. 통합 테스트는 Connect 가 없어 Gradle 이 스케줄러를 켠다 (ADR 0004)
- 메시지: key = orderId, value = payload JSON, 헤더 `id`(= outbox id) · `type` (ADR 0005)
- 멱등 두 겹: 같은 메시지 재전달은 `processed_message`, 내용이 같은 재요청은 주문별 기록 (ADR 0006)
- 실패: 일시 오류는 제자리 무한 재시도, 영구 오류는 `<토픽>.DLT` → `tools/dlt-replay`로 재처리. retry 토픽은 순서 때문에 안 씀 (ADR 0012)
- 내부 구조: 헥사고날 + DDD, 도메인 모델과 JPA 엔티티 분리, ArchUnit으로 의존 방향 검사 (ADR 0002). notification만 단순 구조
- 트레이싱: OpenTelemetry Java agent 가 span(HTTP·Kafka·JDBC·Redis)·로그를 만들어 OTLP → Alloy → Tempo·Loki, Grafana로 조회. 메트릭은 Micrometer → Prometheus. outbox `traceparent` → Kafka 헤더 → 리스너 span 으로 주문 한 건 = trace 하나, 스케줄러 relay 는 저장한 문맥을 현재로 두고 보낸다 (ADR 0013, 0029)

## 3. 지금까지 한 일 (PR)

| PR | 내용 |
|---|---|
| #430 | 쇼핑몰 헤더의 알림 종을 PC 에서 검색창 옆에서 내 정보 뒤로 옮김 |
| #429 | 홈 배너와 팝업에서 다른 사이트(`https://`)로 갈 수 있음. 도메인을 보이고 새 창으로 엶 ([ADR 0059](adr/0059-managed-posts.md)) |
| #428 | 쇼핑몰 헤더에 알림 종(안 읽은 개수·최근 알림·모두 읽음), 알림 읽음 표시 ([ADR 0026](adr/0026-restock-notification.md) 7절) |
| #427 | eodiya(`eodiya.klmin.dev`)를 klmin.dev 계정의 클라이언트로 등록(EC2 에서만 켬) ([ADR 0070](adr/0070-shared-klmin-account.md)) |
| #426 | SSO 세션이 끝났거나 다시 로그인한 뒤에 다른 서비스에서 로그아웃해도 400 에서 멈추지 않고, 그 로그인의 인가 기록을 지우고 모든 서비스에 알림 ([ADR 0071](adr/0071-logout-by-id-token-hint.md)) |
| #425 | 차트라인(`chart.klmin.dev`)을 klmin.dev 계정의 클라이언트로 등록(EC2 에서만 켬), 쇼핑몰 권한 `roles` 는 쇼핑몰 토큰에만 넣음 ([ADR 0070](adr/0070-shared-klmin-account.md)) |
| #424 | 인증 화면·인증 메일을 쇼핑몰이 아닌 **klmin.dev 계정**(여러 서비스가 함께 쓰는 로그인)으로, 처리방침·약관을 계정용과 쇼핑몰용으로 나눔 ([ADR 0070](adr/0070-shared-klmin-account.md)) |
| #423 | Gateway 와 모든 서비스가 쇼핑몰 클라이언트에 나간 access token 만 받음(`aud` 확인). 같은 로그인을 쓰는 다른 서비스의 토큰은 401 ([ADR 0069](adr/0069-access-token-audience.md)) |
| #422 | kafka-exporter 가 Kafka 보다 먼저 뜨면 바로 종료해 5~6번 재시작하던 것을 initContainer 로 기다리게 함 |
| #421 | Kafka Connect 가 Kafka 보다 먼저 뜨면 1분 뒤 스스로 종료해 재시작되던 것을 5분까지 기다리게 함 (`default.api.timeout.ms`) |
| #420 | EKS 에서 앱이 한꺼번에 뜰 때 ArgoCD repo-server 와 Kafka Connect 가 재시작을 되풀이하지 않게 프로브 여유를 늘림 (`deploy/argocd/values.yaml`) |
| #419 | 가입이 거절돼도 비밀번호·코드까지 입력이 모두 남고(화면이 `POST /signup` 을 JSON 으로 보냄), 아이디 형식을 입력하는 동안 알려 줌 ([ADR 0044](adr/0044-social-login-email-verification.md)) |
| #418 | 관리자가 아닌 사용자에게는 관리자 화면의 메뉴를 숨기고, 안내에 "쇼핑몰로 가기"(`/api/me` 의 `shopUrl`)와 "다른 계정으로 로그인" 버튼을 보임 |
| #417 | 개발용 시드 사용자를 기본으로 넣지 않고 로컬·CI 에서만 켬: 새 배포 환경에서 설정을 빠뜨려도 비밀번호가 공개된 관리자가 생기지 않는다 |
| #416 | EC2 운영도 파라미터 스토어의 비밀번호로 첫 최고 관리자 `orderly_owner` 를 저절로 만들고, 그 아이디로는 가입할 수 없다 ([ADR 0066](adr/0066-super-admin.md)) |
| #415 | EKS 첫 최고 관리자의 아이디를 `admin` 에서 `orderly_owner` 로 바꿈 ([ADR 0066](adr/0066-super-admin.md)) |
| #413 | 관리자 화면에서 최고 관리자가 관리자 권한을 주고 빼고 기록을 봄 ([ADR 0067](adr/0067-admin-role-management.md)) |
| #411 | EKS 를 명령 하나로 켜고 끈다: Terraform `deploy/eks/base`·`infra`·`cdn`, 스크립트 `scripts/eks.ps1` ([ADR 0068](adr/0068-eks-terraform-lifecycle.md)) |
| #410 | 최고 관리자 역할 `SUPER_ADMIN`, 새 환경에서는 설정의 비밀번호로 첫 최고 관리자를 저절로 만듦 ([ADR 0066](adr/0066-super-admin.md)) |
| #402 | 상품 상세에서 받은 쿠폰이 사라지지 않고 "받음"으로 남는다 ([ADR 0028](adr/0028-coupon-saga-step.md)) |
| #401 | 관리자 통계에 회원을 닉네임 대신 로그인 아이디로 보인다: `GET /admin/users` ([ADR 0049](adr/0049-sales-statistics.md)) |
| #400 | 관리자 화면에서 상품을 등록하면서 대표 이미지도 함께 올린다 ([ADR 0021](adr/0021-product-catalog-images.md)) |
| #399 | 관리자 화면: 메뉴를 바꾸거나 목록 쪽을 넘기면 맨 위부터, 뒤로 가면 보던 자리부터 보인다 |
| #397 | Tempo 2.10 → 3.1: 없어진 `compactor`·`ingester` 설정을 옮기고, S3 업로드를 종료 때가 아니라 30초쯤 뒤로 ([ADR 0040](adr/0040-observability-s3-storage.md) 4절) |
| #398 | Redis 컨테이너의 IP 가 바뀌면 최대 10분 동안 로그인이 안 되던 문제 수정: Lettuce 의 DNS 캐시를 2초로 ([시나리오 27](scenarios/27-redis-outage.md)) |
| #396 | 판매순을 주문부터 검색까지 확인하는 시나리오 36 과 CI e2e ([시나리오 36](scenarios/36-sales-sort.md)) |
| #395 | 실행 중에 지워진 검색 색인을 재시작 없이 다시 만듦 (내용은 `scripts/resend-*.sh` 로 다시 보냄) |
| #394 | 카테고리를 누르면 검색하지 않은 글자를 헤더 검색창에 남기지 않음 |
| #393 | 검색 조건의 타입이 틀리면(`minPrice=abc`) 400 메시지를 한국어로 |
| #392 | 상품 목록 판매순: order-service 가 최근 30일 판매 수량을 5분마다 세어(V22) 새 토픽 `sales.events` 로 알리고 search 가 색인 ([ADR 0064](adr/0064-sales-sort.md)) |
| #391 | 상품 검색: 단어마다 이름이나 카테고리에서 찾고 설명은 보지 않음 ([ADR 0063](adr/0063-search-name-and-category.md)) |
| #390 | 상품 상세: 상품 목록으로 돌아갈 때 검색 조건을 지키고, 다른 상품으로 넘어가면 앞 상품의 수량을 남기지 않음 |
| #389 | 상품 검색: 띄어쓰기·기호가 달라도 찾고, 최신순을 등록한 순서로 ([ADR 0062](adr/0062-search-spacing-and-newest.md)) |
| #388 | 상품 리뷰 최신순을 cursor 로 이어 읽고, 목록마다 읽는 저장소와 페이징을 정함 ([ADR 0061](adr/0061-list-paging.md)) |
| #387 | 실제 사이트에서 네이버 로그인을 끔: 검수 전에는 등록한 계정만 로그인된다. 개인정보 처리방침에서 네이버를 뺌 ([ADR 0044](adr/0044-social-login-email-verification.md)) |
| #386 | 상품 검색을 cursor 로 이어 읽는다: 넘기는 사이 상품이 빠져도 건너뛰지 않고 10,000건 한도가 없다. 관련도 점수를 다른 문서에 흔들리지 않게 고정 ([ADR 0060](adr/0060-search-cursor.md)) |
| #385 | 문서: README 앞에 화면과 해결한 문제, 단계 표는 맨 뒤로 |
| #377 | 문서: README 에 운영 환경 인프라 구성도 |
| #376 | 관리자 쿠폰 e2e 가 주문서의 쿠폰 선택 칸을 정확한 이름으로 찾는다(#375 의 "받아서 쓰기" 이름과 겹쳐 main 에서 실패) |
| #375 | 주문서에서 쿠폰을 받아 바로 적용하고, 상품 상세에도 받을 수 있는 쿠폰을 보인다 ([ADR 0028](adr/0028-coupon-saga-step.md) 화면) |
| #374 | 쿠폰을 받으면 화면 아래에 사용 기한과 쿠폰함 링크를 잠깐 보인다(`@commerce/ui/toast`). 일부만 취소하면 쿠폰이 돌아오지 않는다는 안내 |
| #373 | 별점순을 평균이 높은 순, 같으면 리뷰 많은 순으로. order V21 이 이미 색인한 상품을 다시 알린다 ([ADR 0054](adr/0054-rating-sort.md) 결정 3) |
| #372 | 최근 본 상품을 넓은 화면에서 오른쪽 막대로, 좁으면 맨 아래로. 필터를 바꿔도 배너·앞의 목록을 두고, 홈에서 내 포인트를 뺀다 ([ADR 0055](adr/0055-recent-products.md) 결정 4) |
| #371 | 상품 상세의 평가와 리뷰를 "리뷰"로 합치고, 머리의 "내 주문"을 "주문 내역"으로. 결제·환불 내역은 그 화면에서 연다 |
| #370 | 저장된 닉네임의 띄어쓰기를 없앤다: 예전 회원·예시 회원, 기본값과 DB 제약 (auth V10, [ADR 0044](adr/0044-social-login-email-verification.md) 구현 메모) |
| #369 | 새 화면은 맨 위부터, 뒤로 가면 보던 자리부터 보인다 (React Router `ScrollRestoration`) |
| #368 | 관리자가 공지와 팝업도 올리고 끈다: `posts` 에 자리 `NOTICE`·`POPUP`(coupon V5), 공지사항 화면 `/notices`·홈 공지 한 줄·홈 팝업 (ADR 0059 결정 7) |
| #367 | 이벤트·배너의 기간을 년월일 달력으로 고르고(`packages/ui` 의 `DatePicker`), 이벤트 카드·홈 배너·관리 목록을 다듬는다 |
| #366 | [ADR 0059](adr/0059-managed-posts.md) 관리자가 이벤트와 홈 배너를 올리고 끈다: coupon-service `posts`(coupon V4), `GET /posts`(로그인 없이)·`/admin/posts` |
| #365 | [ADR 0058](adr/0058-events-page.md) 이벤트 페이지 `/events`(로그인 없이 봄): 신규가입 혜택·전 회원 쿠폰·선착순 100명 쿠폰, 예시 쿠폰 둘(coupon V3) |
| #364 | [ADR 0057](adr/0057-signup-coupon.md) 가입하면 신규가입 쿠폰(3만 원 이상 3,000원 할인) 한 장 자동 지급: coupon-service 가 `auth.events` 소비, 쿠폰에 발급 방법(coupon V2) |
| #363 | [ADR 0056](adr/0056-conversion-rate.md) 관리자 통계에 구매 전환율: 그날 산 회원 ÷ 방문자, `GET /admin/sales` 의 날마다 `buyers` |
| #362 | 예시 회원 12명과 예시 리뷰 39개(auth V9, order V20). 닉네임이 모두 "예시"로 시작하고 로그인 수단·주문이 없다 ([ADR 0051](adr/0051-reviews.md) 7) |
| #360 | 시드 상품 25개 → 55개: 사진(Amazon Berkeley Objects, CC BY 4.0)·상세 정보·재고 (product V10, inventory V12) |
| #359 | [ADR 0055](adr/0055-recent-products.md) 최근 본 상품: 브라우저에 20개까지 두고 홈·상품 상세에 한 줄로 (서버 저장 없음) |
| #358 | 없는 주소 화면의 탭 제목을 "페이지를 찾을 수 없습니다"로 (사용자·관리자 화면) |
| #357 | EC2 경보를 Discord 로: 웹훅 주소를 SecureString 에서 읽어 alertmanager 로만 넘긴다. 사이트 설정에 `DISCORD_WEBHOOK_PARAM` 을 넣어야 켜진다 ([deploy/ec2/README](../deploy/ec2/README.md)) |
| #356 | Debezium 커넥터가 멈추면 바로 알고 다시 시작: 경보 `ConnectorStalled`(heartbeat 토픽이 끊김), compose·EC2 의 `connect-watchdog` 이 FAILED 커넥터를 30초마다 다시 시작 ([ADR 0004](adr/0004-debezium-outbox-relay.md)) |
| #355 | 의존성 재시도 확인(`scripts/check-gradle-retry.sh`)이 바쁜 러너에서 실패해 main CI·배포가 멈추던 것: 가짜 저장소가 뜰 때까지 60초 기다리고, 안 뜨면 이유를 알리며 실패 |
| #354 | outbox relay 의 코드 기본값을 Debezium 으로, 스케줄러는 `OUTBOX_RELAY_ENABLED=true` 옵션으로 ([ADR 0004](adr/0004-debezium-outbox-relay.md)). 브라우저 E2E 도 Debezium 으로 돈다 |
| #353 | 화면 정리: 내역에 보이던 서버 내부 영어 사유·오류 원문, 초까지 나오던 시각, 휴대폰에서 넘치던 상품명·금액·버튼, 주문서의 재고·포인트 초과 안내, 카드 제목 태그·탭 제목, 다크 모드 대비 |
| #352 | EC2·compose 전체 실행의 outbox 를 스케줄러 대신 Debezium 으로: 배포가 커넥터 등록 → 서비스 롤링 → 남은 행 다시 보내기 순으로 바꾼다(`deploy/ec2/outbox-relay.sh`). `OUTBOX_RELAY_ENABLED=true` 하나로 스케줄러로 되돌린다 ([ADR 0004](adr/0004-debezium-outbox-relay.md)) |
| #351 | 커넥터를 처음 연결하는 도중에 Connect 가 죽으면 outbox 메시지를 잃던 문제: outbox 커넥터를 `snapshot.mode=no_data` 로 ([ADR 0004](adr/0004-debezium-outbox-relay.md) 위험 5, [시나리오 5b](scenarios/05-connector-outage.md)). Debezium relay(k8s)만 해당하고 EC2 는 스케줄러 relay 라 영향 없음 |
| #350 | [ADR 0054](adr/0054-rating-sort.md) 별점순·리뷰 많은 순: order-service `product_ratings`(V19) → 새 토픽 `review.events` → search 색인(`sort=rating`·`reviews`), 이미 있는 리뷰는 맞추기 스케줄러가 채움, EC2 배포가 토픽을 먼저 만듦 |
| #348 | [ADR 0053](adr/0053-review-reply.md) 판매자 답글: 리뷰마다 하나(order V18), `/admin/reviews/{id}/reply`, 관리자 "리뷰 관리"에서 쓰기·고치기·지우기, 상품 화면의 리뷰 아래에 표시 |
| #347 | [ADR 0052](adr/0052-review-helpful.md) 리뷰 "도움돼요": order-service `review_helpfuls`(V17)·`/reviews/{id}/helpful`, 리뷰 도움순 정렬, 상품 화면의 버튼, 처리방침 |
| #346 | Debezium 모드에서 replication slot 을 만드는 중에 쓴 outbox 메시지가 유실되던 경쟁 조건 수정([ADR 0004](adr/0004-debezium-outbox-relay.md) 위험 4): 읽기 시작점(`confirmed_flush_lsn`)이 정해진 slot 만 준비된 것으로 본다. main k8s 의 시나리오 22a 가 가끔 실패하던 문제의 유력한 원인. k8s 워크플로에 실패 시 메시지 흐름 진단 추가 |
| #345 | [ADR 0051](adr/0051-reviews.md) 별점·리뷰: order-service `reviews`(V16)·`/reviews`·`/admin/reviews`, auth-service `/users/nicknames`, 상품 목록·상세·주문 상세와 관리자 "리뷰 관리" 화면, 처리방침·이용약관 |
| #344 | [ADR 0050](adr/0050-wishes.md) 찜: product-service `wishes`(V9)·`/wishes`, 상품 목록·상세의 하트, "찜한 상품" 화면 |
| #343 | [ADR 0049](adr/0049-sales-statistics.md) 매출 통계: 주문 장부 뷰 `sales_ledger`(order V15)에서 총·계정별·물품별 매출(`GET /admin/sales/**`), 회원 이름 `GET /admin/users/nicknames`(auth), 관리자 "통계" 메뉴 |
| #342 | [ADR 0048](adr/0048-daily-visitors.md) 하루 방문자 수: 사용자 화면이 `POST /api/visits`, Gateway 가 Redis HyperLogLog 로 날짜마다 셈, 관리자 홈에 오늘·최근 30일. 처리방침에 방문 쿠키 추가 |
| #341 | k8s CI(kind)의 ArgoCD redis 이미지를 Docker Hub 에서 받는다. 차트 기본 저장소(ECR Public)의 익명 다운로드 한도로 main 배포가 두 번 멈춰서 |
| #340 | [ADR 0047](adr/0047-product-detail-content.md) 상품 상세 정보 화면: 사용자 상세에 "상세 설명"·"상품 정보" 표, 관리자 상품 화면에서 입력·수정, 관리 이력 표시 |
| #339 | [ADR 0047](adr/0047-product-detail-content.md) 상품 상세 정보 백엔드: `product_details`(상세 설명·상품 정보 표), `GET /products/{id}/detail`(공개)·`PUT /admin/products/{id}/detail`(ADMIN), 관리 이력 `DETAIL_CHANGED`, 시드 25개 예시 내용 |
| #338 | 상품 둘러보기는 로그인 없이(사용자 결정 2026-12-25): 홈·검색·상품 상세를 열고, 장바구니·주문·내 정보에서 로그인. 비회원 주문·비로그인 장바구니는 하지 않음. 관리자는 그대로(로그인 하나 + `ADMIN` 역할) |
| #337 | 후속 30: 개인정보 처리방침(`/privacy`)·이용약관(`/terms`). 로그인 없이 보이고 로그인·가입 화면과 푸터에서 연결. 본문은 `packages/ui/src/legal.tsx` 하나 |
| #336 | 문서: 이메일 인증·소셜 로그인을 켠 것과 배포 끊김 0건([시나리오 35](scenarios/35-ec2-edge-rolling.md) 35c) |
| #335 | 후속 30: 바꾼 닉네임이 다른 화면에 바로 보임. `/api/me` 가 auth-service `/userinfo` 에 지금 닉네임을 물음(2초 안에 답이 없으면 ID token 의 이름) |
| #334 | 후속 30: 비밀번호 보기 아이콘, 소셜 가입에서 회사가 준 이메일 고정("다른 이메일 사용"으로 바꿈), 닉네임 띄어쓰기 금지 |
| #333 | 문서: auth-service 롤링 배포의 끊김 0건([시나리오 35](scenarios/35-ec2-edge-rolling.md) 35b) |
| #332 | 후속 30 [ADR 0044](adr/0044-social-login-email-verification.md) 44-5: EC2 메일을 Resend(SMTP 로그인·STARTTLS)로 보낼 수 있게. SES 는 선택으로 남김 |
| #331 | 문서: 적용이 끝난 [ADR 0039](adr/0039-ec2-screens-cloudfront-s3.md)·[0042](adr/0042-ec2-edge-single-cloudfront-no-caddy.md) 채택 |
| #330 | 문서: Gateway·auth-service 첫 롤링 배포의 끊김 측정([시나리오 35](scenarios/35-ec2-edge-rolling.md)) |
| #329 | [ADR 0046](adr/0046-ec2-edge-rolling-port-pair.md) 46-3: EC2 에서 Gateway·auth-service 를 호스트 포트 두 개로 번갈아 롤링(`rollout.sh`). 첫 배포에서 서비스마다 502 5건([시나리오 35](scenarios/35-ec2-edge-rolling.md)) |
| #328 | [ADR 0046](adr/0046-ec2-edge-rolling-port-pair.md) 46-2: ALB 대상 그룹에 8001·8087 을 더 등록하고 헬스체크를 readiness 로(Terraform·콘솔 절차) |
| #327 | [ADR 0046](adr/0046-ec2-edge-rolling-port-pair.md) 46-1: Gateway·auth-service 가 종료할 때 ALB 가 뺄 때까지 요청을 계속 받는 대기(`TrafficDrain`, 기본 0) |
| #326 | 문서: EC2 배포 때 Gateway·auth-service 를 끊지 않는 방식 [ADR 0046](adr/0046-ec2-edge-rolling-port-pair.md) 채택(호스트 포트 두 개를 번갈아) |
| #325 | CI: Maven Central 429 로 CI·release 가 실패하던 것을 줄임(의존성을 약 1분까지 다시 받기, 일부만 빌드할 때 캐시를 지우지 않기) |
| #324 | 문서: 후속 30 앞단 경로(ALB 규칙 15, CloudFront 동작 둘) 적용 기록(4-9절), 사이트 설정 파라미터 이름 정정 |
| #321 | Gateway: Redis 가 멀쩡한데 세션 읽기가 가끔 2초 멈춰 503 이 되던 것: Lettuce 가 소켓 읽기를 끈 채로 두는 경쟁([redis/lettuce#3982](https://github.com/redis/lettuce/issues/3982))을 `RedisAutoReadConfig` 로 우회 |
| #320 | 후속 30 [ADR 0044](adr/0044-social-login-email-verification.md) 44-5 코드: SES 발송 어댑터(`auth.mail.sender` = smtp·ses, 인스턴스 역할), Terraform `email_verification`·`social_providers`(기본 꺼짐), 소셜 client secret 은 SecureString 에서 `deploy.sh` 가 auth-service 로만, 설정이 일부만 있으면 컨테이너를 바꾸기 전에 멈춤 |
| #319 | 코드 검사: 화면 ESLint 를 타입을 보는 규칙(`recommendedTypeChecked`)으로 강화, 안 쓰는 변수는 오류로 |
| #318 | gateway 테스트가 부하에 따라 깨지던 것: 끊긴 slow 요청이 늦게 끝나며 다음 테스트의 `LAST_API` 를 덮어쓰지 않게 함 |
| #317 | 코드 검사: 컴파일 때 버그 검사(Error Prone), 기본 등급이 ERROR 인 검사만 막고 경고는 끔 |
| #316 | outbox 메트릭 테스트가 GC 에 따라 NaN 으로 실패하던 것: Micrometer Gauge 가 상태 객체를 약한 참조로 들어, 테스트가 `OutboxMetrics` 를 필드로 붙잡게 함(운영은 Bean 이 붙잡아 영향 없음) |
| #315 | 코드 검사: Spotless 포맷 검사(palantir-java-format, main 과 달라진 Java 파일만, `check` 에서 막음)와 `.githooks/pre-push`(포맷·화면 lint·타입) |
| #314 | 후속 30 44-4: 내 계정 화면 `/my-account`(닉네임 변경·이메일 등록·소셜 로그인 연결·해제, 로그인 수단은 하나 이상 남김), [시나리오 34](scenarios/34-my-account.md) |
| #313 | 후속 30 44-3: 카카오(OIDC)·네이버(사용자 정보 API) 로그인, 회사마다 client id 로 켬, [시나리오 33](scenarios/33-social-login.md) 33e |
| #312 | 후속 30 44-2b: 구글 로그인, 소셜 첫 로그인의 가입 마무리(이메일 코드·닉네임)와 기존 계정 연결(코드를 맞힌 뒤에만), `user_identities`(V8), 로컬·CI 용 가짜 OIDC 서버, [시나리오 33](scenarios/33-social-login.md) |
| #311 | 후속 30 44-2a: 화면에 로그인 아이디 대신 무작위 닉네임(`users.nickname` → ID token `nickname` → `/api/me`) |
| #310 | 후속 30 44-1b: 이메일 코드로 비밀번호 재설정(가입되지 않은 이메일에도 같은 답, 바꾸면 모든 기기 로그아웃), 계정 화면 입력 규칙·칸별 오류, [시나리오 32](scenarios/32-password-reset.md) |
| #309 | 시나리오 14 스크립트가 CI 의 낮은 rate limit 에 걸려 끊기던 것: 장바구니 조회·주문도 429 면 다시 보냄 |
| #308 | 후속 30 44-1a: 가입할 때 이메일 6자리 코드 인증, [시나리오 31](scenarios/31-email-verification.md) |
| #307 | 경보 `KafkaDown`(critical): 브로커·kafka-exporter 가 멈추면 lag·DLT 지표도 사라져 다른 경보가 못 울리던 틈을 메움. promtool 규칙 테스트(`scripts/check-alert-rules.sh`) |
| #306 | 검색 화면: 세부 조건을 PC 는 왼쪽·모바일은 필터 창에, 가격대 바로 고르기, 적용된 조건 하나씩 빼기, 24개씩 "상품 더 보기" |
| #305 | 내 주문에서 결제하지 않은 주문을 "결제 대기" 배지로 구분(`GET /orders` 에 `awaitingPayment`) |
| #304 | 결제 전 주문에 결제 기한 시각을 보이고(`GET /orders/{id}/saga` 에 `paymentDueAt`, 자동 취소와 같은 계산) 취소 문구를 "결제하지 않고 취소"로 구분 |
| #303 | 검색 조건을 고르는 즉시 적용("적용" 버튼 없앰, 가격은 Enter·칸을 벗어날 때) |
| #302 | 시드 상품 12개 → 25개, 직접 그린 SVG 를 실제 상품 사진(Amazon Berkeley Objects, CC BY 4.0)으로 바꿈 (product V6, inventory V11) |
| #301 | 헤더에 내부 id 대신 로그인 아이디(ID token `preferred_username` → `/api/me` 의 `loginId`). 뒤에 #311 이 닉네임으로 바꿈 |
| #300 | 장바구니에서 고른 상품만 주문하고 수량을 바로 바꿈(수량이 저장된 뒤에 주문서를 엶) |
| #299 | 문서: 후속 31 끝. EC2 토스 결제 취소의 "환불 완료" 확인 기록, [ADR 0045](adr/0045-refund-status-events.md) 채택 |
| #298 | 사용자가 취소한 주문의 마지막 단계를 "실패"가 아니라 "완료"로 보임. 자동 취소는 "취소됨" |
| #297 | 후속 31 45-4: 환불 거절·재시도·완료 [시나리오 30](scenarios/30-refund-status.md) |
| #296 | 누른 동작이 실패하면 화면 아래 글씨 대신 알림 창으로 알림(`@commerce/ui/error-alert`, web·admin) |
| #295 | 후속 31 45-3: 주문 상세와 취소 내역에 환불 상태 표시, 환불이 끝날 때까지 갱신 |
| #294 | 후속 31 45-2: order-service 환불 상태 읽기 모델 `order_refunds` 와 주문 조회의 환불 상태 |
| #293 | 후속 31 45-1: 환불 시작·완료·실패를 `payment.events` 로 발행(outbox), PG 영구 거절은 재시도를 멈추고 경보, 관리자 재시도 API, 가짜 PG 환불 거절 주입 |
| #292 | 결제·취소 결과가 날 때까지 주문 화면 대신 처리 중 안내를 보임(30초가 지나면 단계별 화면) |
| #291 | 토스 클라이언트 키 자리에 비밀 키를 넣어도 배포 로그에 값을 찍지 않음 |
| #290 | 토스 API 개별 연동 키면 결제창, 결제위젯 키면 위젯(키 접두사로 선택). Terraform 이 개별 연동 테스트 키도 받고 라이브 키는 거절 |
| #289 | 후속 31 [ADR 0045](adr/0045-refund-status-events.md) 제안: 환불 결과를 `payment.events` 로 알리고 주문에 환불 상태를 보임 |
| #288 | 후속 29-4b [시나리오 29](scenarios/29-toss-test-payment.md): EC2 에서 토스 테스트 결제 한 번(결제 대기·위젯·승인·주문 완료, 완료 후 취소·환불, 결제 안 하면 10분 뒤 보상), [ADR 0043](adr/0043-toss-payments-test-integration.md) 채택. 42-2 적용 기록(4-9절) |
| #287 | `deploy.sh` 가 토스 클라이언트 키 형식도 검사(끝에 복사된 `.` 으로 결제위젯이 401 이던 것) |
| #286 | release-retry 가 띄운 release(GITHUB_TOKEN)는 끝나도 deploy-ec2 가 안 떠서, release 마지막 단계가 deploy-ec2 를 직접 띄움 |
| #284 | 후속 29-4a [ADR 0043](adr/0043-toss-payments-test-integration.md) 43-4a: EC2 Terraform `payment_gateway`·`toss_client_key` + SecureString 을 `deploy.sh` 가 payment-service 에만, EKS 차트 `payment.*` + Secret `toss-payments`, 결제위젯 테스트 키만 |
| #283 | 후속 29-3 [ADR 0043](adr/0043-toss-payments-test-integration.md) 43-3: 화면이 `GET /api/payments/checkout` 으로 결제창 종류를 받아 가짜 PG 면 테스트 결제 버튼, 토스면 결제위젯(비회원, `@tosspayments/tosspayments-sdk` v2), 돌아오는 주소 `/orders/:id/payment/success`·`fail`, `TOSS_CLIENT_KEY` |
| #282 | 후속 29-2 [ADR 0043](adr/0043-toss-payments-test-integration.md) 43-2: `TossPaymentGateway`(`payment.gateway=toss`): 승인·paymentKey 조회·전체·부분 취소(`Idempotency-Key`, 부분 취소는 취소 내역으로 중복 확인), 결과 모름은 조회로 확정, `payments.payment_key`(V10), `TOSS_SECRET_KEY` |
| #281 | 후속 29-1 [ADR 0043](adr/0043-toss-payments-test-integration.md) 43-1: Saga 결제 대기 `AWAITING_PAYMENT`, `POST /orders/{id}/payment`(202·200·409 code·404), 대기 시간 지나면 결제 취소 없이 보상(`PAYMENT_WAIT_EXPIRED`), V13, 화면 "테스트 결제" 버튼, 스모크 `pay_order`(조회 0.5초, CI rate limit) |
| #280 | 후속 30 [ADR 0044](adr/0044-social-login-email-verification.md) 제안: 소셜 로그인(Google·Kakao·Naver) auth-service 중개, 가입 이메일 코드 인증, 이메일이 겹치면 코드 확인 후 연결, 메일은 Mailpit·SES |
| #279 | 후속 29 [ADR 0043](adr/0043-toss-payments-test-integration.md) 제안: 결제를 토스페이먼츠 테스트 결제로, Saga 에 `AWAITING_PAYMENT`, EC2 콘솔 적용 현황 4-9절 |
| #268 | Claude Code 하네스 `.claude/`: 빌드·검증·읽기 명령 허용 목록, 훅(머지된 Flyway 마이그레이션 수정·커밋/PR 의 Claude attribution 차단), skill `ship-pr`·`new-adr`, 서브에이전트 `consistency-reviewer`(push 전 분산 정합성·보안 P0/P1 리뷰, 기준은 AGENTS.md 체크리스트를 그대로 읽음) |
| #267 | release-retry: main CI 를 다시 돌려 통과하면(마지막 release 실패·대기 중 release 없음·main 최신 미배포일 때) release 를 workflow_dispatch 로 다시 돌림 |
| #266 | EC2 compose: 별칭으로 묶은 `!reset` 을 Compose v2 가 무시해 인프라 호스트 포트·앱 빌드 설정이 남던 것을 서비스마다 직접 적어 고침, CI 에서 Compose v2·v5 둘 다 확인 |
| #265 | 후속 28-2 [ADR 0042](adr/0042-ec2-edge-single-cloudfront-no-caddy.md) Caddy 빼기: ALB 대상 그룹 gateway·auth-service + Host·경로·비밀 헤더 규칙 5개, 헤더 지우는 Function, precondition 으로 도메인·CloudFront·화면 S3·잠금 필수, EC2 compose 에서 Caddy·화면 끔, Gateway·auth-service 다시 만들기 |
| #263 | 후속 28-1 [ADR 0042](adr/0042-ec2-edge-single-cloudfront-no-caddy.md) CloudFront 배포 하나: 도메인 셋, Function(`spa-index.js` + Terraform 이 붙이는 `FOLDERS`)이 Host 로 화면 폴더·모르는 Host 404, 서버 경로 13개는 ALB, `screens_on_s3`(bool) |
| #262 | 후속 28-0 [ADR 0042](adr/0042-ec2-edge-single-cloudfront-no-caddy.md) 제안: EC2 앞단을 CloudFront 하나 + ALB → Gateway·auth-service 로, Caddy 제거(ADR 0037 2절·0039 1·2절 대체) |
| #253 | 후속 27-1 [ADR 0041](adr/0041-alloy-high-availability.md) 구현: `config.alloy` 수집마다 `clustering`(자기 지표 빼고), trace 는 `otelcol.exporter.loadbalancing`(DNS `ALLOY_PEERS`, 4319) → 내부 수신 → tail sampling. 차트 `observability.alloy.replicas`(기본 1, EKS 2)·`--cluster.*`·헤드리스 `alloy-cluster`·PDB(2 이상)·노드 분산·롤링 `maxUnavailable: 0`, `kubernetes.alloy` 도 clustering. 경보 `CollectorPeerMissing`(참여 수 < `ALERT_COLLECTOR_PEERS` 5분, 차트가 replicas 로). CI kind 를 Alloy 두 개로 띄워 참여 수·수집 대상 합 확인 |
| #252 | 후속 27-0 [ADR 0041](adr/0041-alloy-high-availability.md) 제안: EKS 만 Alloy 두 개, clustering + 같은 Deployment 안 trace id 로 나눠 보내기, 로컬에서 두 개로 확인 |
| #251 | 경보 문턱값 프로필(ADR 0013 "경보 문턱값"): 규칙 파일 하나에 `${ALERT_<이름>}`, Prometheus entrypoint 가 `infra/prometheus/alert-profiles/<프로필>.env`(demo = 지금까지 값, prod = ADR 0013 표의 운영 값)와 같은 이름의 환경 변수로 채워 띄움(숫자·시간이 아니거나 없는 프로필이면 기동하지 않음). compose `ALERT_PROFILE`(기본 demo)·`ALERT_<이름>`, EC2 Terraform `alert_profile`(기본 prod)·`alert_overrides`(사이트 설정, 이름은 프로필 파일로 검사), 차트 `observability.alerts.profile`·`overrides`(EKS prod). `scripts/check-alert-rules.sh` + CI `infra / alert-rules`(프로필별 promtool, compose 가 이름을 모두 넘기는지, EC2 조합), 차트 사본 diff |
| #250 | 후속 26-3 EKS 차트: `observability.storage`(bucket·prefix·region·IRSA annotation·키 Secret·createBucket)가 있으면 Loki·Tempo 를 S3 설정 사본으로, ServiceAccount `observability-storage`, WAL PVC, 버킷 만들기 initContainer(`infra/obs-s3/ensure-bucket.sh`, compose 와 같은 파일). 환경마다 접두사(`OBS_PREFIX`, 예: `eks-`). CI kind 를 차트 안 RustFS 로 S3 모드로 돌리고 다시 띄운 뒤 버킷에 올라갔는지 확인 |
| #249 | 후속 26-2 EC2: Terraform `observability_bucket`(이미 있는 버킷, 리전은 버킷의 것)으로 사이트 설정 `OBS_*`·인스턴스 역할 `loki/*`·`tempo/*` 객체 권한 + 버킷 목록(없는 객체가 404 가 되게, 수명 주기·버킷 정책은 건드리지 않음), `deploy.sh` 가 `OBS_BUCKET` 이 있으면 S3 덧붙임 파일 + `docker-compose.ec2-obs-s3.yml`(로컬 키 빼고 인스턴스 역할), 덧붙임 파일의 리전 입력은 `OBS_S3_REGION`. `terraform test` 에 `observability.tftest.hcl` |
| #248 | 후속 26-1 [ADR 0040](adr/0040-observability-s3-storage.md) 제안 + S3 설정: `infra/loki/loki.s3.yaml`·`infra/tempo/tempo.s3.yaml`(값은 환경변수, 접두사 `loki/`·`tempo/`, compactor 보존, 정상 종료 때 올림), `infra/docker-compose.obs-s3.yml`(기본값, 버킷이 없으면 만드는 `obs-bucket-init`, WAL 볼륨). CI `infra` 의 `obs-s3` 가 `scripts/smoke-obs-s3.sh` 로 RustFS 에 올라가고 WAL 을 지워도 S3 에서 다시 찾는지 확인 |
| #247 | Gateway·auth-service 의 Redis 재연결 대기 상한을 1초로(Lettuce 기본은 30초까지 늘어 Redis 가 되살아나도 늦게 붙음, `REDIS_RECONNECT_MAX_DELAY`) |
| #246 | 문서: 후속 25 코드 완료, #239~#245 기록 |
| #245 | Gateway 토큰 갱신이 잠시 실패하면(auth-service 503 → `server_error` 등) 세션을 두고 503 + `Retry-After`, 거절(`invalid_grant` 등)만 세션을 끝내고 401. 시나리오 27 이 가끔 "Redis 복구 뒤 /api/points/me → 401" 로 실패하던 원인(Redis 가 잠깐 멈춘 것만으로 로그아웃) |
| #244 | 인증 화면에 돌아갈 곳 없이 바로 오면: auth-service `GET /login` 이 로그인했으면 역할 화면(`RoleHome`), 아니면 `/signin`(요청을 저장하지 않아 진행 중인 인가 요청을 덮지 않음). 인증 화면의 `/` 는 `GET login` 으로, `/signin` 은 이미 로그인했으면 `GET login` 으로. browser-e2e 추가 |
| #243 | 후속 25-3 확인 도구: CI `ec2-screens`(shellcheck, SPA 함수 `node --test`, `upload-screens.sh` 를 RustFS 에 실제로 돌려 Cache-Control·Content-Type·옛 자산 남김), `deploy/ec2/check-cdn.sh`(전환 뒤 도메인 확인: 원본 S3/ALB, 캐시 헤더, SPA 경로, API·OIDC 는 ALB, ALB 직접 요청 막힘) |
| #242 | 후속 25-2 deploy-ec2 가 서버 배포 뒤 화면 파일을 S3 에 올림(`deploy/ec2/upload-screens.sh`, 저장소 변수 `SCREENS_BUCKET`): release 이미지에서 꺼내 assets(immutable, 지우지 않음) → 그 밖(no-cache) → `index.html` 순서 |
| #241 | 후속 25-1 [ADR 0039](adr/0039-ec2-screens-cloudfront-s3.md) Terraform: 비공개 버킷 + OAC, 도메인마다 CloudFront 배포(`s3_screens` 의 화면만 S3, Gateway·SAS 경로는 ALB), SPA 함수, ALB 잠금(`alb_cloudfront_only`: 비밀 헤더 + CloudFront 원본 대역), 헬스체크 `/healthz`, `CDN_TRUSTED_PROXIES`(사용자 IP), CI `terraform`(mock 공급자 `terraform test`) |
| #240 | 후속 25-0 [ADR 0039](adr/0039-ec2-screens-cloudfront-s3.md) 제안: EC2 화면 정적 파일을 CloudFront → S3 로(web → admin → auth 하나씩) |
| #239 | 문서: 후속 24 완료 기록(태그 `v0.24-bearer-revocation`, README 상태 표에 후속 24) |
| #238 | 화면에서 개발 용어 빼기: 인증 화면 "Orderly 계정", 주문 상세 "주문 처리 단계"(진행/되돌림), 서버의 이벤트 코드·영문 실패 원인 대신 한국어 안내(취소·응답 없음은 `CANCELLED` 가 된 뒤에만 "취소했습니다"), 모르는 값은 "처리 중". 관리자 "결제 결과 바꾸기"·밀리초, DLT 안내 절 삭제(운영 안내는 문서로). 공용 BFF 오류 문구에서 상태 코드 제거 |
| #237 | 후속 24-3 [시나리오 28](scenarios/28-bearer-revocation.md): 새 사용자의 기기 둘(Bearer) 중 하나를 기기 API 로 로그아웃하면 그 토큰만 바로 401 `invalid_token`, 다른 기기는 200, 모든 기기 로그아웃이면 화면 세션도 401. compose CI 에 추가, `scripts/lib/auth.sh` `user_token_in`. ADR 0038 채택 |
| #236 | 후속 24-2 [ADR 0038](adr/0038-bearer-token-revocation.md) Gateway `BearerRevocations`: Back-Channel Logout 을 받으면 세션을 지우기 전에 `sid`(없으면 `sub` + 로그아웃 시각, Lua 로 큰 값만)를 Redis 에 access token 수명 + 60초 남기고, Bearer 요청만 `MGET` 으로 확인해 401 `invalid_token`. Redis 를 쓸 수 없으면 Bearer 503·Back-Channel 실패(다시 보냄) |
| #235 | 후속 24-1 [ADR 0038](adr/0038-bearer-token-revocation.md) access token 에도 ID token 과 같은 기기 `sid`(SSO 세션 id 해시). 기기 기록이 없으면 넣지 않는다. 서비스는 읽지 않는다 |
| #234 | 후속 24-0 [ADR 0038](adr/0038-bearer-token-revocation.md) 제안: 로그아웃한 로그인의 Bearer access token 을 Gateway 가 바로 거절(Back-Channel Logout 을 Redis 폐기 목록에 남기고 Bearer 만 확인). 설계 문서 12절·README ADR 목록 |
| #233 | 문서: 인증 설계 12절 Redis 장애 한계에 ADR 0036 채택 반영 |
| #232 | 문서: 후속 23 완료 기록(태그 `v0.23-redis-durability`, README 상태 표에 후속 22·23) |
| #231 | 후속 23-3 [시나리오 27](scenarios/27-redis-outage.md): 실제 Redis 를 멈추고 되살리며 재시작 뒤 세션 유지, 멈춘 동안 503·쿠키 그대로·비로그인 검색 200, 복구 뒤 같은 쿠키로 200, 로그인 503·실패 횟수 유지를 compose CI 에서 확인(`scripts/smoke-redis-outage.sh`, 로그인 흐름은 `scripts/lib/bff.sh`). auth-service 의 503 이 Redis 명령 타임아웃 기본값(60초)으로 2~3분 뒤에 나가던 것을 Gateway 와 같은 2초로. ADR 0036 채택 |
| #230 | 후속 23-2 [ADR 0036](adr/0036-redis-session-durability.md) Redis 가 멈춘 동안 Gateway·auth-service 가 500 대신 503 + `Retry-After: 5`(Problem Details 또는 안내 HTML, 세션·쿠키를 끝내지 않음). Gateway `SessionStoreUnavailableHandler`·`CommitResponseFilter`, auth-service `SessionStoreUnavailable` 필터(로그인 잠금 fail-closed). 화면은 이 503 이면 로그인을 시작하지 않고 "잠시 후 다시", 조회는 5초 간격 세 번까지 재시도. 지표·경보 `SessionStoreUnavailable` |
| #229 | 인증 화면에서 바로 로그인하면(돌아갈 곳 없음) ADMIN 은 관리자 화면, 그 밖은 사용자 화면으로 |
| #228 | 화면: 로그인 화면으로 넘어갈 때 화면 틀이 깜빡이지 않게 |
| #227 | [ADR 0037](adr/0037-ec2-host-mode.md) EC2 도 호스트 방식(`app.`·`admin.`·`auth.<도메인>`)으로 바꿀 수 있게, 롤링을 맡는 Caddy 는 남김. 사이트 설정 `CADDY_MODE` 로 고름(운영은 아직 `path`), Terraform `admin_domain`·`auth_domain` |
| #226 | 후속 23-1 [ADR 0036](adr/0036-redis-session-durability.md) Redis 영속화: AOF(`appendfsync everysec`, RDB 끔) + `maxmemory`·`noeviction`. compose·EC2 는 볼륨 `redis-data`(메모리 한도 320m·256mb), helm 은 Deployment → StatefulSet + PVC(1Gi, 96mb). compose CI·k8s argocd CI 의 BFF 로그인 스모크가 Redis 를 재시작한 뒤에도 같은 쿠키로 `/api/me` 200 을 확인 |
| #225 | 후속 23-0 [ADR 0036](adr/0036-redis-session-durability.md) 제안: Redis 를 다시 띄워도 로그인이 남고(AOF + 볼륨), 멈춘 동안은 503 + `Retry-After` 로 답하며 로그인 잠금은 fail-closed. 설계 문서 12절·README·PROGRESS 연결 |
| #224 | EC2 롤링 전에 `keys-init` 으로 키 볼륨 권한을 맞춤(새 키 볼륨이 root 소유라 앱이 키를 못 만들던 것) |
| #223 | 문서: 후속 22 완료 기록 (PROGRESS PR 표·현재 위치) |
| #222 | 후속 22 [ADR 0035](adr/0035-backchannel-logout-retry.md) Back-Channel Logout 다시 보내기: 처음에는 클라이언트마다 바로 한 번 보내고, 실패한 클라이언트만 auth DB `backchannel_logout_retry`(V5)에 남긴다. 스케줄러(1초 간격, 인스턴스마다)가 행을 한 행씩 `FOR UPDATE SKIP LOCKED` + lease 30초로 집어 다시 보내고, 간격은 2초부터 두 배씩 최대 60초, 기한은 로그아웃 + access token 수명(15분). 미루기·지우기는 집을 때의 `attempts` 가 그대로일 때만(lease 가 끝나 다른 인스턴스가 집은 행을 건드리지 않음). `sid` 없는 알림(sub 만)은 다시 보내지 않는다. 목록 저장이 실패해도 로그아웃은 성공(`queue_failed`). 지표 `auth_backchannel_logout_retry_total{client,result}`. Gateway 는 같은 sid 알림을 다시 받아도 200 |
| #221 | 문서: PROGRESS 3절 PR 표에 #219·#220 |
| #220 | 문서: [인증 재구성 설계](auth-sas-bff-design.md) 5절·12절의 refresh token 재사용 탐지 설명을 후속 19([ADR 0031](adr/0031-refresh-token-rotation.md)) 기준으로 고침(옛 토큰이 다시 오면 그 인가 기록 삭제). 재사용을 감지해도 Gateway 에 알리지 않는 것은 ADR 0034 결정 그대로(다음 갱신이 거절되어 세션이 끝나고 access token 은 최대 15분) |
| #219 | search `ElasticsearchProductAdapter` 문서 쓰기(`_update`)에 `require_alias=true`: ES 가 막 떠서 별칭 `products` 를 아직 모를 때 같은 이름의 색인을 자동으로 만들려다 별칭이 살아난 뒤 400 → DLT 로 가던 것(시나리오 17e 간헐 실패 추정 원인)을 404 → 리스너 재시도로. DLT 로 옮길 때 WARN 로그, `smoke-search.sh` 17e 실패 시 DLT 예외 헤더 출력, 시나리오 17 문서에 경위. 원인은 추정이라 이후 CI 에서 17e 재발 여부를 본다 |
| #218 | 문서: 후속 21 태그 `v0.21-auth-hardening`(PROGRESS 현재 위치·후속 21 행, README 상태 표) |
| #217 | 문서: 후속 21 마무리(PROGRESS 후속 21 행 완료·현재 위치) |
| #216 | 후속 21-2 [ADR 0034](adr/0034-backchannel-logout.md) OIDC Back-Channel Logout: auth-service 가 다른 기기 로그아웃·다른 기기 모두·OIDC 로그아웃·기기 없는 예전 세션 로그아웃(sub 만) 때 클라이언트마다 logout token(`typ: logout+jwt`, `events`, `sid`·`sub`, 2분, 같은 서명 키)을 `backchannel-logout-uri`(`GATEWAY_INTERNAL_URL` + `/logout/connect/back-channel/<클라이언트>`)로 한 번 보낸다(연결 1초·응답 2초, 실패는 로그·`auth_backchannel_logout_total{client,result}`, 로그아웃은 성공). refresh token 까지 지운 뒤에 보낸다. ID token `sid` 는 인가 기록의 `device_id` 로 찾은 기기 SSO 세션 id 의 SHA-256 base64url(SAS 와 같은 식, Pod·재시작과 무관)로 늘 넣는다. Gateway 는 `oidcLogout().backChannel()` + Redis 세션 목록(`RedisOidcSessionRegistry`: `gateway:bff:oidc:session·sid·sub:*`, 14일) + 세션 저장소에서 바로 지우는 `BackChannelSessionDeleter`. k8s edge 의 `/logout` 은 Exact 로(그 아래 back-channel 주소는 내부 전용). browser-e2e 는 다른 기기 로그아웃 뒤 그 브라우저의 `/api/me` 401 을 확인 |
| #215 | 후속 21-1 [ADR 0033](adr/0033-gateway-private-key-jwt.md) Gateway 클라이언트 인증 `private_key_jwt`: Gateway 가 자기 키(`gateway.bff.client-key`: 주입 PEM + kid → 개발용 키 파일, 임시 키 없음)로 client_assertion(`aud` = SAS 공개 issuer)을 서명해 인가 코드 교환·refresh 에 붙이고 공개키를 `GET /bff/jwks` 로 내보낸다. auth-service 는 두 클라이언트를 `PRIVATE_KEY_JWT` + `jwk-set-url`(`GATEWAY_CLIENT_JWKS_URL`) + RS256 으로 등록(예전 시크릿 행은 지움, `client_secret_basic` 거절). 공유 시크릿·`ClientSecretSource`·compose `oauth-secrets-init`(→ 키 볼륨 권한만 맞추는 `keys-init`)·helm `oauthClientSecrets`(→ `gatewayClientKey`, hook Job 이 Gateway 키 Secret 생성) 제거 |
| #207 | EC2 첫 부팅(user-data)에 Docker Buildx 플러그인 설치(`buildx_version`): `deploy.sh` 가 서버에서 connect 이미지를 빌드하는데 Compose v5 는 buildx 0.17+ 를 요구하고 Amazon Linux docker 패키지의 것은 낮다 |
| #213 | 화면에 보이는 상호를 `commerce-saga` 에서 **Orderly** 로(주문 order + 질서 있는 orderly). 공용 로고(`packages/ui` Brand, 아이콘 글자 `O`)·세 화면 탭 제목·인증 화면 제목과 안내문·관리자·사용자 화면 바닥글. 저장소·패키지(`@commerce/*`)·설정 경로 이름은 그대로 |
| #214 | 세 화면 파비콘을 Vite 기본 아이콘에서 Orderly 로고로. 화면 로고처럼 둥근 사각형에 `O`, 색은 화면마다 주색(사용자 남색·관리자 주황·인증 보라). `favicon.svg` 를 새로 두고 `favicon.ico`(16·32·48) 는 SVG 를 못 쓰는 브라우저용 |
| #212 | release CI 게이트를 워크플로마다 범위 안 가장 최근 커밋의 실행으로 판정(뒤 커밋에서 통과하면 앞 커밋의 일시 실패는 지나감, 지나간 실패는 notice 로 출력). backend 는 바뀐 모듈만 빌드하므로 커밋마다(`PER_COMMIT`). compose CI 스모크의 화면·경로 확인은 `scripts/lib/smoke-check.sh`(`page_has`·`status_is`·`redirect_is`·`redirect_has`)로 준비될 때까지 다시 시도(15번 × 2초)하고 실패하면 어느 확인인지와 마지막 값을 출력 |
| #210 | 인프라 이미지를 정확한 버전으로 고정(compose `postgres:18.7-alpine`·`redis:8.12.1-alpine`·`caddy:2.11.9-alpine`·`alpine:3.24.4`, helm `postgres:18.7-alpine`·`redis:8.4.9-alpine`)하고 EC2 `deploy.sh` 는 앱 이미지만 pull. 움직이는 태그(`postgres:18-alpine`)가 새 이미지로 바뀌어 설정이 그대로인데 배포 때 Postgres 가 다시 만들어졌다(cc8a332 배포). 버전 올리기는 dependabot PR |
| #209 | Gateway `ClientIpResolver`: rate limit IP 를 `X-Forwarded-For` 맨 오른쪽 하나가 아니라 오른쪽부터 `gateway.trusted-proxies` 를 건너뛴 첫 주소로(auth-service 와 같은 규칙, ADR 0032). EC2 ALB → Caddy 두 겹에서 모든 사용자가 ALB 주소 하나의 버킷을 나눠 쓰던 문제 |
| #208 | 화면 구분: 관리자 주색 주황·어두운 헤더·주황 띠, 인증 주색 보라·왼쪽 계정 안내 패널 2단, 사용자 남색 그대로. `Brand` 에 `labelClassName` |
| #206 | 후속 20 [ADR 0032](adr/0032-login-lock-per-client.md) 로그인 잠금 아이디 + 클라이언트 IP: `auth:login-fail:client:<ip>|<loginId>`(문턱 `login-max-failures` 5, 그 IP 만 잠금)·`auth:login-fail:account:<loginId>`(문턱 `account-max-failures` 30, 모든 IP 잠금), 실패는 둘 다 올리고 성공은 클라이언트 키만 지움. `ClientIpResolver`: forwarded 필터가 감싸기 전 원래 요청의 연결 주소가 `auth.trusted-proxies`(compose docker 사설 대역, k8s Envoy Pod 대역)면 `X-Forwarded-For` 를 오른쪽부터 믿는 대역을 건너뛴 첫 주소(EC2 ALB → Caddy 두 겹), 아니면 연결 주소. 시나리오 26 |
| #205 | 후속 19 [ADR 0031](adr/0031-refresh-token-rotation.md) refresh token 회전: SAS `reuseRefreshTokens=false`, 인가 기록 저장소 데코레이터가 옛 토큰 해시를 Redis(`auth:rt-rotated:*`, 남은 수명만큼)에 두고 다시 오면 그 인가 기록 삭제(`auth_refresh_token_reuse_total`), 새 토큰 만료는 처음 만료로 자름. Gateway `SingleFlightAuthorizedClientManager`: 갱신이 필요할 때만 `gateway:bff:refresh-lock:<세션>:<클라이언트>`(SET NX PX 10초), 잡은 요청은 세션 저장소를 다시 읽고 갱신 뒤 바로 저장, 못 잡은 요청은 100ms 마다 다시 읽어 바뀐 토큰을 씀(10초 넘으면·Redis 오류면 직접 갱신), `gateway_bff_token_refresh_total{result}`. CI compose 는 access token 45초로 동시 API 스모크. 시나리오 25 |
| #204 | 후속 18 [ADR 0030](adr/0030-order-coupon-precheck.md) 주문 전 쿠폰 확인: coupon `GET /coupons/mine/{id}/usability`(쿠폰 단계와 같은 `checkUsable`, 남의 쿠폰은 `COUPON_NOT_FOUND`), order 가 가격 → 재고 → 쿠폰 순으로 확인(토큰 릴레이, 1초, 서킷 브레이커, fail-open, `order_coupon_check_skipped_total`), 409 `couponRejection`, 화면은 쿠폰을 빼고 다시 읽음. 시나리오 24b 409·24d 두 결과 허용 |
| #203 | 후속 17 마무리(ADR 0029 채택, ADR 0013 상태 줄, PROGRESS·README, 시나리오 11 agent 전환 뒤 결과, 태그 `v0.18-otel-agent`) |
| #202 | 후속 16 마무리(PROGRESS·README, ADR 0028 채택, 태그 `v0.17-coupon`) |
| #201 | 후속 16-3 화면: 사용자 쿠폰함(받기·내 쿠폰), 주문 폼 쿠폰 선택(최소 주문 금액·만료로 거름, 결제 = 총액 − 할인 − 포인트), 주문 상세 할인·줄별 할인 몫·환불 미리보기(줄 금액 − 몫), Saga 쿠폰 단계(쿠폰을 쓴 주문에만). 관리자 쿠폰 만들기(기간은 일 수)·발급·사용 현황. Vitest + Playwright e2e(관리자가 만든 쿠폰을 받아 주문 → 쿠폰 단계 → 주문 취소로 복원). 시나리오 24 CI 결과 |
| #200 | 후속 16-2 order: 요청 `userCouponId`·`couponDiscount`, 할인 배분(최대 나머지, BigInteger)·V12(`orders.user_coupon_id`·`coupon_discount`, `order_lines.discount_share`, `order_sagas.coupon_discount`·`coupon_used`), Saga `USING_COUPON`·`RESTORING_COUPON`·`PARTIAL_RESTORING_COUPON`(마지막 줄까지 취소하는 건만, 쿠폰 단계 타임아웃 포기도 복원), 부분 취소 환불 = 줄 금액 − 몫, `OrderCompleted.couponDiscount`(필드 추가). 시나리오 24(24a~24f) |
| #191 | outbox 스케줄러 relay 의 같은 키 순서 역전 수정 |
| #190 | 후속 17-2 Grafana 대시보드: 서비스 상세·Kafka·Saga 흐름·주문 따라가기 |
| #189 | 후속 17-1 trace·로그를 OpenTelemetry Java agent 로(메트릭은 Micrometer 그대로, [ADR 0029](adr/0029-opentelemetry-java-agent.md) 제안) |
| #188 | 후속 16-1 coupon-service: 쿠폰 정의·선착순 받기(조건부 UPDATE)·내 쿠폰·관리자 API, `coupon.command`(`UseCoupon`·`RestoreCoupon`) → `coupon.reply`, 주문별 사용 기록(`order_id` 유니크)·복원이 먼저 와도 안전, outbox·processed_message·정리 스케줄러, compose·Helm·EC2·CI·Gateway 등록 |
| #187 | 후속 16-0 [ADR 0028](adr/0028-coupon-saga-step.md) 쿠폰 Saga 단계 설계 |
| #186 | 후속 15-2 시나리오 18 재측정(인스턴스 1·3 × 묶음 1·10·50·200): 인스턴스 하나 hot 약 3.5배·spread 약 4.5배, 인기 상품 한 행은 인스턴스를 늘려도 그대로. ADR 0027 채택, 묶음 크기 100 유지, PROGRESS·README, 태그 `v0.16-batch-commit` |
| #185 | 후속 15-1 inventory 배치 리스너: 한 번 poll 한 커맨드를 한 트랜잭션에서 처리·한 번 커밋(커맨드 사이 flush·clear), 예외면 되돌리고 한 건씩 + `BatchListenerFailedException`(DLT 원인은 원래 예외로). 묶음 전에 재고 행을 상품 id 순으로 선잠금, 주문 완료·해제·반환도 재고 → 예약 순(인스턴스 간·주문 완료와 교착 방지). 컨테이너 묶음 observation 을 끄고 커맨드마다 trace 를 잇는다 |
| #184 | 후속 15-0 [ADR 0027](adr/0027-inventory-command-batch-commit.md) 재고 커맨드 묶음 커밋 설계 |
| #182 | 후속 14-2 사용자 화면: 상품 상세에서 품절이면 "재입고 알림 신청"·"신청됨 · 신청 취소"(그사이 입고면 409 안내), 알림 화면에 재입고 알림(상품 이름·상세 링크)과 신청 목록·취소(실패 안내). 시나리오 23(`smoke-restock-notification.sh`, e2e 두 모드·k8s: 신청 → 입고 → 알림 한 번, 살 수 있으면 409, ACTIVE 신청이 있을 때 옛 이벤트 무시, 취소), Playwright |
| #181 | 후속 14-1 notification: V3(`product_availability`·`restock_subscriptions`, 알림에 `product_id`·`subscription_id`, 주문 알림 유니크를 부분 인덱스로), `restock` 패키지(헥사고날): 신청 API(멱등·살 수 있으면 409·100개 상한), `inventory.events` 리스너(version 이 클 때만, 살 수 있음이면 ACTIVE 신청 NOTIFIED + 신청마다 알림). 신청과 알림은 상품 행 락, 상한은 사용자 advisory 락으로 줄 세움. 알림 화면이 주문 없는 알림을 읽게 함 |
| #180 | 후속 14-0 [ADR 0026](adr/0026-restock-notification.md) 재입고 알림 설계 |
| #179 | 후속 13 마무리(PROGRESS·README, ADR 0025 채택, 시나리오 22 결과, 태그 `v0.14-stock-availability`) |
| #178 | 후속 13-3 사용자 화면: 첫 목록도 search-service 로(카드 "구매 가능"·"품절", 상품마다 재고를 묻지 않음, 검색 503 이거나 색인이 비면 product 목록 + 상품별 재고), 검색 조건 "품절 제외"(`inStockOnly`), 품절이면 카드 주문·상세 바로 주문·주문 폼 수량 입력을 막음. Playwright(목록 품절·품절 제외, 상세, 주문 폼) |
| #177 | 후속 13-2b 주문 전 재고 확인: inventory `GET /stocks?ids=`(최대 50, 행 없음 = 0), order 가 가격 확인 다음 트랜잭션 전에 확인해 모자라면 409 `insufficientStock`, 확인 실패(1초 타임아웃·오류·서킷 열림)면 건너뛰고 Saga 로(`order_stock_check_skipped_total{reason}`). 같은 키 동시 요청이 그사이 커밋되면 그 주문을 돌려줌. 화면 409 안내, smoke-saga 2 를 409 로·2b(마지막 1개를 둘이 동시에 → 하나 완료, 하나 재고 예약 실패 취소) |
| #176 | 후속 13-2 search: 상품 CDC(LSN)와 재고 이벤트(version)가 같은 문서를 쓰므로 두 쓰기를 painless 스크립트 업데이트로, 각자 `product_version`·`stock_version` 만 비교(옛 외부 버전 문서는 재색인 없이 `_version` 을 옮겨 적음). `inventory.events` 리스너(타입 없음·키 불일치·JSON null 은 DLT), 검색 결과 `inStock`·조건 `inStockOnly`. 시나리오 22(`smoke-stock-availability.sh`, e2e 두 모드·k8s) |
| #175 | 후속 13-1 inventory: 계약 `StockAvailabilityChanged`·토픽 `inventory.events`(키 상품 id). V10 `availability_version`, 예약 조건부 UPDATE 가 0 이 될 때 같은 UPDATE 에서 올리고 `RETURNING`, 해제·반환·관리자 조정은 도메인이 전후 비교. 처음 한 번 알림은 앱 스케줄러(`FOR UPDATE SKIP LOCKED`, OutboxWriter: 마이그레이션이 outbox 에 직접 넣으면 Debezium 모드에서 행이 남음). `GET /stocks/{id}` 행 없음 = 0, 다시 보내기 스크립트 |
| #174 | 서비스 간 동기 호출 정비(ADR 0016 보완): order → product 조회를 HTTP Interface(`@ImportHttpServices`, `spring.http.serviceclient.*`)로, Resilience4j 서킷 브레이커(`order_http_client_circuit_state{client}`), 연결 거절 재시도 유지. 벌크헤드·rate limit 은 두지 않음 |
| #173 | 후속 13-0 [ADR 0025](adr/0025-stock-availability-read-model.md) 품절 검색 읽기 모델 설계 |
| #172 | 후속 12 마무리(PROGRESS·README, ADR 0024 채택, 태그 `v0.13-partial-cancel`) |
| #171 | 후속 12-4 사용자 화면: 주문 상세에서 완료된 주문의 상품을 골라 취소·반품(돌려받을 금액 미리보기, 현금 먼저), 취소된 줄 표시, 취소·반품 내역, 기한(완료 후 7일) 표시. 규칙은 순수 함수 + Vitest, Playwright e2e(부분 취소 → 남은 상품 취소) |
| #170 | 후속 12-3 order: 취소 건 `order_cancellations`·`orders.completed_at`(V11), Saga `PARTIAL_REFUNDING_PAYMENT → PARTIAL_REFUNDING_POINT → PARTIAL_RETURNING_STOCK`(타임아웃이면 끝까지 재전송, `current_cancellation_id` 와 다른 응답은 무시), `POST /orders/{id}/cancellations`(409 code 로 구분, 남의 주문 404), 완료 후 전체 취소도 같은 경로. notification `OrderPartiallyCancelled`(V2 유니크에 취소 건 포함). 시나리오 21, 20a 갱신 |
| #169 | 문서: EC2 배포는 실제로 띄우지 않은 구성임을 밝히고, 배포 흐름·서비스 롤링을 Mermaid 로 (이후 12-08 부터 실제로 띄워 자동 배포함. #207·#224, `deploy/ec2/README.md`) |
| #168 | 문서: Kafka·Debezium 전달 경로(`kafka-debezium.md`)와 주문 Saga 오케스트레이션 흐름(`saga-orchestration-kafka.md`) |
| #167 | order → product 상품 조회가 연결 거절일 때만 간격을 두고 다시 시도(롤링 중 DNS 에 먼저 들어간 새 컨테이너). 타임아웃·HTTP 오류는 그대로 바로 503, ADR 0016 보완 |
| #166 | 후속 12-2 point `RefundPointPartially`(`point_refunds` V6, 사용 포인트 한도, 내역 `PARTIAL_REFUND`), inventory `ReturnStockLines`(V9 `returned_cancellation_id`, 확정이면 다시 입고·예약 중이면 해제, 돌려받은 줄은 해제·확정·통째 반환에서 빠짐) |
| #165 | 문서: EKS 배포 흐름·클러스터 구성도(Mermaid), EC2(push)와 EKS(pull) 비교 |
| #164 | 후속 12-1 부분 취소 계약 7개(모두 `cancellationId`) + payment `RefundPaymentPartially`: `payment_refunds`(V9) 에 기록하고 바로 응답, PG 부분 환불은 보정 스케줄러가 트랜잭션 밖에서(환불 id = 멱등 키), 결제 금액 한도 |
| #163 | 후속 12-0 [ADR 0024](adr/0024-partial-cancellation-and-return.md) 부분 취소·반품 설계 |
| #162 | EC2 한 대 배포 구성: Terraform(VPC·ALB·EC2), GitHub Actions OIDC + SSM 으로 밀어 넣기, 바뀐 서비스만 롤링. 이때는 실제 AWS 에 만들지 않음(12-08 부터 실제 배포) |
| #161 | 문서: 후속 11 마무리(PROGRESS PR 표·현재 위치, README 상태 표, 태그 `v0.12-stock-lock`) |
| #160 | 후속 11-2 시나리오 18 재측정: 바꾸기 전·바꾼 inventory 를 같은 Docker 환경에서 인스턴스 1·3 × hot·spread 로 비교. 인기 상품 + 인스턴스 3개 약 153 → 217건/s, 나머지는 그대로 → ADR 0023 채택 |
| #159 | 후속 11-1 재고 예약: 잠그지 않고 확인(없는 상품·부족은 락 없이 거절) → 예약·outbox INSERT → 조건부 UPDATE(`available >= :q`, Postgres uuid 순서). 0행이면 `StockReservationRaceException` 으로 트랜잭션 통째 롤백 → 제자리 재처리 때 재고 부족으로 거절. 해제·확정·반환·관리자 조정은 그대로 |
| #158 | 후속 11-0 [ADR 0023](adr/0023-stock-reserve-conditional-update.md) 재고 예약 락 보유 시간 줄이기 설계 |
| #155 | CI: PR 진입점 `ci.yml` 하나(바뀐 파일로 영역 선택, 영역 워크플로는 `workflow_call`), main 룰셋 필수 체크 `ci-passed` 하나 |
| #152 | 문서: 후속 10 마무리(PROGRESS PR 표·현재 위치, 태그 `v0.11-trace`) |
| #151 | 후속 10: 단계 타임아웃 재전송·결제 보정도 주문의 trace 에 잇기 (Saga·결제 행 `traceparent`, `TraceContinuation`, ADR 0022, 시나리오 11d) |
| #150 | 문서: 아키텍처를 한 문서로 (`docs/architecture.md`: 서비스·저장소·토픽 표, Saga·인증 시퀀스, outbox·멱등·검색 흐름). README·AGENTS·PROGRESS 2절에서 링크 |
| #142 | 문서: README 를 후속 9 기준으로 다시 정리(지금 상태 표, 화면 절, 아키텍처 그림, UUID 예시, 시나리오 20) |
| #141 | 문서: 후속 9 마무리(PROGRESS PR 표·현재 위치, 태그 `v0.10-catalog`) |
| #140 | 후속 9-6 관리자·인증 화면 톤: 공용 로고 `Brand`(`packages/ui`), 관리자 sticky 헤더·"상품 관리" 메뉴·바닥글, 인증 화면(로그인·가입·로그인 기기) 배경·로고·카드 그림자 |
| #139 | 후속 9-5b 사용자 화면: 상품 카드 그리드(이미지·이름·가격·재고 상태·담기·주문), 상품 상세 `/products/:id`(수량·장바구니 담기·바로 주문), 주문서 수량 파라미터, 장바구니·내 주문 썸네일·카드. e2e 카탈로그 |
| #138 | 후속 9-5a 사용자 화면 틀: sticky 헤더(로고·검색·장바구니 개수·내 주문·내 정보 메뉴·로그아웃), 카테고리 메뉴, 넓은 레이아웃·바닥글, 브랜드 색. e2e 헤더 |
| #137 | 후속 9-4 관리자 화면: 상품 카테고리 선택, 대표 이미지 업로드(jpg·png·webp 2MB, 미리보기), 목록·상세 썸네일, 관리 이력에 카테고리·이미지 변경. BFF 호출이 FormData 면 Content-Type 을 비움 |
| #136 | 후속 9-3 검색 색인: `product.cdc.products` 에 `category_code`·`image_key` 열 추가(추가만), ES `category`·`imageKey`(기존 색인에 매핑 추가), 검색 `category` 필터·결과 `imagePath`, 기존 행 다시 보내기 `scripts/resend-product-cdc.sh`. 시나리오 16·17f |
| #135 | 후속 9-2 대표 이미지: RustFS(S3 API, 비공개 버킷)에 `POST /admin/products/{id}/image`(시그니처 검사·2MB, 저장소 먼저 → DB 한 트랜잭션), 읽기 `GET /products/{id}/images/{파일}`(immutable 캐시·sandbox). 카테고리별 시드 상품 7개·시드 이미지, compose·Helm `rustfs` |
| #134 | 후속 9-1 카테고리: product V4 `categories`(고정 8개)·`products.category_code`·`image_key`, `GET /products/categories`, 등록·수정 `categoryCode`(선택, 없는 코드 400), 관리 이력에 카테고리 |
| #133 | 후속 9-0 [ADR 0021](adr/0021-product-catalog-images.md) 상품 카탈로그: 카테고리 고정 목록, 대표 이미지 한 장(RustFS), 상품 상세, 화면 개편은 데이터 뒤에 |
| #132 | 문서: 후속 8 완료 정리(PROGRESS PR 표·현재 위치, 태그 `v0.9-order-cancel`, ADR 0020 상태) |
| #131 | 후속 8-3 주문 취소 화면: 주문 상세 "주문 취소"(한 번 더 확인), 배지 "취소 요청됨", Saga 단계 "재고 반환"·마지막 "주문 취소", 취소가 끝날 때까지 다시 갱신(다른 탭에서 취소해도). e2e 완료된 주문 취소 |
| #130 | 후속 8-2 주문 취소 Saga·API: `POST /orders/{id}/cancel`(접수 202, 이미 취소 200, 남의 주문 404, 멱등). 진행 중이면 요청만 기록하고 다음 정방향 성공 응답에서 보상, 완료 후면 `COMPLETED → CANCELLING_PAYMENT → REFUNDING_POINT → RETURNING_STOCK → CANCELLED`(없던 단계는 건너뜀). order V9 `cancel_requested_at`, `OrderCancelled.afterCompletion`. 완료 후 취소는 Saga 처리 시간 지표에 다시 세지 않음. 시나리오 20(20a 완료 후·20b 결제 중·20c 남의 주문) |
| #129 | 후속 8-1 계약 `ReturnStock`/`StockReturned`, `OrderCancelled.afterCompletion`(Boolean, 옛 메시지 호환). inventory 예약 `RETURNED`(확정분은 재입고, 예약 중이면 해제, 늦은 `OrderCompleted` 는 무시), 재고 수량 bigint(V7), 관리자 입고 상한은 늘릴 때만 |
| #128 | 후속 8-0 [ADR 0020](adr/0020-order-cancellation.md) 주문 취소: 진행 중이면 다음 응답에서 보상, 완료 후면 같은 Saga 의 결제 환불 → 포인트 환불 → 재고 반환, 기한·부분 취소 없음 |
| #127 | 후속 7 관리자 재고 조정 ([ADR 0019](adr/0019-admin-stock-adjustment.md)): inventory `POST/GET /admin/stocks/{id}/adjustments`(증감·행 락·`stock_adjustments` 이력·`Idempotency-Key` 필수, 가용보다 많이 빼면 409, 예약분 합계 상한), Gateway `/api/admin/stocks/**`, 관리자 상품 화면 재고 카드(결과 모르는 조정은 같은 키로 확인, 관리자별 sessionStorage) |
| #126 | 후속 6-3 AGENTS 일시 예외 제거, ADR 0018 완료, PROGRESS·옛 id 설명 정리, 태그 `v0.8-uuidv7` |
| #125 | 후속 6-2 사용자·알림 id UUIDv7: auth 가 가입 때 UUIDv7, 토큰 `sub` = userId UUID(소문자 표준 표기), 메시지 계약 6종의 `userId`, order·point·payment·notification `user_id`, product `changed_by`, 기기 기록 `auth:device:<uuid>`, 알림 id·커서 `before` UUID. 서비스는 `sub` 가 UUID 가 아니면 401(`OAuth2TokenValidator`, 전에는 500). 시드 사용자 고정 UUID(`…8001-…`), auth V3(id 1000 부터) 삭제. 화면 id 표시는 UUID 끝 8자 |
| #124 | 후속 6-1 상품 id UUIDv7: product 가 등록 때 UUIDv7, inventory·order·search `product_id`, `ReserveStock.Line`, CDC 색인(ES `id` keyword), 시드 상품 고정 UUID(`…8000-…`, `scripts/lib/products.sh`). e2e 가입 화면 입력 경쟁 수정 |
| #123 | 후속 6-0 [ADR 0018](adr/0018-uuidv7-ids.md): 밖으로 나가는 id 는 UUIDv7(앱이 저장 전 생성), 내부 추가 전용 로그는 bigint. 출시 전 일괄 변경(마이그레이션·계약 제자리 수정, AGENTS 일시 예외) |
| #122 | 문서: 후속 5 완료 정리(PROGRESS PR 표, 태그 `v0.7-sso-bff`) |
| #121 | 대시보드 오류 응답 비율이 데이터 없을 때 0 으로 보이게 |
| #120 | 후속 5-6 로그인 기기: 기기 = SSO 세션(브라우저). 로그인 때 기기 기록(Redis `auth:device:<userId>`, 세션 속성에 기기 id), SAS 인가 기록에 `device_id` 를 붙여 기기별로 refresh token 회수. 인증 화면 `/devices`(목록·기기 하나·다른 기기 모두 로그아웃, `GET/DELETE /sessions`, CSRF), 남의 기기 404·지금 기기 400·미로그인 401. OIDC 로그아웃은 이 기기만. 삭제 순서 인가 기록 → SSO 세션 → 기기 기록(실패해도 다시 지울 수 있게). `/api/me` 에 `devicesUrl`, 사용자 화면 "로그인 기기" 링크. 시나리오 19 |
| #98 | 대시보드에 Saga 완료·HTTP·JVM·컨테이너·디스크 패널 추가, 음수 consumer lag 수정 |
| #119 | 후속 5-4 인증 화면 SPA(`frontend/apps/auth`, 로그인·가입, 로컬 5175 가 SAS 경로를 프록시): auth-service 임시 화면 제거, 로컬 `AUTH_ISSUER` 기본값 5175, Helm·Caddy·compose 에 인증 화면, 스크립트는 `<base>/csrf` JSON 으로 CSRF 토큰 |
| #118 | 후속 5-3c 기존 `/auth` API 제거, 시나리오 스크립트는 SAS 스크립트용 클라이언트로 토큰을 받는다. compose 의 `AUTH_SERVICE_URL` 제거 |
| #117 | 후속 5-3d compose 전체 실행: 앱 compose·Caddy 호스트/경로 방식·OAuth 클라이언트 시크릿 init·커넥터 등록 init(`connectors-init`, Caddy 가 완료를 기다림), CI compose 잡이 CDC·검색까지 확인 (#116 은 base 브랜치 삭제로 닫혀 다시 열었다) |
| #115 | 후속 5-3b 화면 SPA 이미지·Helm edge 호스트/경로 방식(SAS 경로는 auth-service, 나머지는 화면), Next 화면 제거 |
| #114 | 후속 5-5 관리자 화면 SPA(Vite + React, `gateway-admin` 클라이언트, 관리자 호스트) |
| #113 | CI: k8s argocd 잡이 이미지와 차트를 같은 커밋(PR head)으로 쓰게 |
| #110 | 후속 5-3a 사용자 화면 SPA(`frontend/apps/web`, Vite + React 19, BFF 세션 쿠키로 같은 출처 `/api`, 토큰 모름), pnpm workspace·`packages/ui` |
| #109 | ArgoCD sync 결과(배포 완료·sync 실패·Degraded)를 Discord 로 알림 |
| #108 | 후속 5-2 Gateway BFF: `oauth2Login`(코드 등록, 공개 `AUTH_ISSUER`·내부 `AUTH_INTERNAL_URL`, PKCE), `/oauth2/authorization/auto` 클라이언트 자동 선택(`ADMIN_CLIENT_HOST`)·`return_to`(같은 출처 경로만), 토큰은 Redis 세션(`GW_SESSION`)·`TokenRelay`·refresh 갱신, 세션 없는 API 401, 쿠키 CSRF(`XSRF-TOKEN`), `POST /logout` → SAS OIDC 로그아웃, 서비스로 쿠키 안 넘김. issuer 통일(기존 토큰도 `AUTH_ISSUER`, 서비스 9개 `AUTH_INTERNAL_URL/oauth2/jwks`). SCG 는 Spring 기본 전달 헤더 처리 대신 믿는 프록시의 Proto/Host/Port 만 반영(rate limit IP 보호), userinfo 미사용. Bearer 요청은 그대로 |
| #107 | 후속 5-1 auth-service → SAS: 표준 엔드포인트(issuer `AUTH_ISSUER`, 서명 키·JWKS 그대로), Flyway V4 SAS 스키마(PostgreSQL 맞춤·hash 인덱스), SSO 세션 Redis(`AUTH_SESSION`), 임시 로그인 화면 `/signin`·처리 `POST /login`(실패 제한 그대로)·가입 폼 `POST /signup`·`GET /csrf`(세션 CSRF), 토큰 `sub`=userId·`roles` 를 토큰마다 DB 에서, 고정 클라이언트 upsert(시크릿: 외부 → 개발용 파일 → 기동 실패), SSO 로그아웃 때 인가 기록 삭제·끝난 기록 정리, 경로 방식(`use-prefix`), k8s hook Job 이 `oauth-client-secrets` 생성. 기존 `/auth/*` API 는 5-3 까지 유지 |
| #106 | 후속 5-0 [ADR 0017](adr/0017-auth-sas-gateway-bff-spa.md): auth-service → SAS(OIDC IdP), Gateway → BFF, 화면 → Vite SPA 3개, 고정 클라이언트 등록·시크릿 출처, 두 배치 방식. 고려한 안(자체 SSO·SAS·Keycloak / PKCE SPA·SCG BFF·Next BFF / 화면 2·3개 / Next CSR·Vite / DCR)과 대체 범위 표. ADR 0008(일부)·0011(전체)은 상태 줄만 대체 표시 |
| #100 | 4-4절 재고 락 측정(시나리오 18): `scripts/measure-hot-stock.sh` 가 `ReserveStock` 3000건을 `inventory.command` 에 직접 넣고(재고 단계만) 처리량(예약 기록 서버 시각)·리스너 한 건 시간(prometheus)·락 대기(`pg_stat_activity` 0.05초 샘플)를 잰다. 인기 상품 하나 약 150건/s, 인스턴스 3개여도 그대로, 상품이 나뉘면 258건/s → 비관적 락 유지 |
| (이번 PR) | release 가 main CI 를 기다림: 첫 잡 `ci`(`scripts/release-ci-gate.sh`)가 마지막 배포 이후 main 커밋 하나하나의 CI 가 모두 통과해야 넘어감(경로 필터·모듈별 빌드라 뒤 커밋 통과가 앞 실패를 대신하지 않음, 고친 뒤 수동 실행 `ci_from`), 실행이 안 보이는 커밋은 codeql 이 보일 때까지 대기, 실패·취소면 배포 중단. main CI 는 취소하지 않음(concurrency 그룹 = PR 은 브랜치, 그 밖은 실행 id). ADR 0014 "배포 전 main CI 대기" |
| #96 | release 가 바뀐 이미지만 배포(사용자 결정 2026-11-25): `scripts/release-plan.sh` 가 마지막 배포 커밋(`releasedCommit`)과 비교해 바뀐 이미지만 빌드(태그 = 이번 커밋, 나머지는 이전 태그), `release/eks` 에 release 커밋(main 커밋 + `release-tags.yaml`, 부모 = 이전 release·main), 차트 `image.tags.<이름>`, apps 차트가 `release-tags.yaml` 을 `.Files` 로 읽음(이미 등록된 root 변경 없음), rename 은 원래 경로도 판정(`--no-renames`), CI `k8s` 렌더링 확인, ADR 0014 "바뀐 서비스만 배포". |
| #95 | 문서: 후속 4 완료 정리(PROGRESS·README), 머지 커밋에 태그 `v0.6-search-audit` |
| #93 | 문서: 배포 환경 가이드 `docs/deployment-environments.md`(로컬·compose·k8s·ArgoCD·EKS, Helm·values·Application 매핑) |
| #94 | 후속 4-3b 관리자 상품 화면: `/admin/products`(판매 중지 포함 목록·페이지, 상품 등록) → `/admin/products/{id}`(이름·설명·가격·판매 상태 변경, 관리 이력 최근부터: 변경 종류·시각·관리자 id·바뀐 값만 전 → 후, 옮겨 온 옛 가격 이력은 가격만). 서버 액션이 저장 뒤 `refresh()` 로 다시 그림, 입력은 값이 바뀌면 key 로 다시 마운트. 관리자가 아니면 404. 입력 검사·이력 표시 `lib/admin/product-input.ts`(Vitest), Playwright `e2e/admin-products.spec.ts`(등록 → 가격·설명·판매 중지 → 이력 4건 순서·전후 값, 같은 가격 요청은 이력 없음, 일반 사용자 404) |
| #91 | 후속 4-3a 상품 관리 이력(ADR 0010 결정 12): `product_audit_log`(V3, 바꾼 전·후 값을 열로, JSON 없음) 에 등록·정보 수정·가격·판매 상태를 바꾼 관리자(JWT `sub`)·시각과 함께 상품 변경과 같은 트랜잭션으로 남김. 같은 값 요청은 남기지 않음(정보 수정도 값이 같으면 `updated_at` 을 바꾸지 않아 CDC 이벤트도 없음). 기존 가격 이력은 가격만 옮김. 조회 `GET /admin/products/{id}/audit-log`(ADMIN, 최근부터, 페이지). 등록·정보 수정·판매 상태 커맨드에도 관리자 id. 가격 이력 API 는 그대로 |
| #90 | 후속 4-2c 검색 화면: 홈 상품 목록 위에 검색 폼(검색어·최소/최대 가격·정렬, 자바스크립트 없는 GET 폼이라 조건이 URL 에 남음). 조건이 있으면 search-service(`/api/search/products`, 판매 중만), 없으면 지금처럼 product-service 목록. 검색 저장소 503 이면 전체 목록으로 대신 보여 주고 안내, 400 이면 메시지. "검색 결과 N개", 결과에서 바로 담기·주문(가격은 주문 때 다시 확인). URL 값은 `lib/search.ts` 가 걸러냄(Vitest). Playwright `e2e/search.spec.ts`(부분 검색·URL·전체 보기, 가격 범위·정렬), 브라우저 e2e 에 product-cdc 커넥터 등록 |
| #89 | 후속 4-2b search-service(:8089, ADR 0010): `product.cdc.products` 소비 → Elasticsearch 9.5.3 색인. 문서 id = 상품 id, **외부 버전 = 헤더 `__lsn`**(`version_type=external`) → 같은 변경 재전달·늦게 온 옛 변경은 ES 가 409 → 건너뜀(processed_message 없음). tombstone 은 삭제. 본문·키·헤더가 계약과 다르면·문서 거절(400)이면 DLT, ES 장애면 제자리 재시도. 색인 = 별칭 `products` → `products-v1`(없으면 처음에 만듦), ngram(1~2) 분석기로 한글 부분 검색, 매핑 strict. 공개 검색 API `GET /search/products`(q·minPrice·maxPrice·onSaleOnly·sort relevance/price-asc/price-desc/newest·page·size ≤100, 앞 10,000건), ES 장애면 503(상품 목록·주문은 영향 없음). REST 직접 호출(RestClient, 공식 클라이언트 안 씀 → OpenSearch 로 바꿀 여지). 지표 `search_indexing_lag_seconds`·`search_indexed_total{result}`. Gateway `/api/search/**`(GET, 공개). compose·Helm(StatefulSet + PVC, `node.store.allow_mmap=false`, ECK 안 씀)·CI(e2e·browser-e2e·k8s·release 이미지 11개)에 ES·search-service. 시나리오 17(`smoke-search.sh`: 부분 검색, 가격 변경 반영 시간, 판매 중지, 옛 변경 무시, ES 중단 중 503 → 재개 후 따라잡음(compose)). 테스트: 도메인·리스너·컨트롤러 단위, 실제 ES(버전·한글·필터·정렬), Kafka → ES 통합 |
| #82 | 후속 4-2a 상품 테이블 CDC: Debezium `product-cdc` 커넥터(compose `infra/connect/product-cdc.json`, Helm `KafkaConnector`, `values.services.product-service.cdc`)가 `products` 의 열 6개만(`column.include.list`) 변경 후 행(`ExtractNewRecordState`)으로 `product.cdc.products`(키 = 상품 id `ExtractField$Key`, 헤더 `__lsn`·`__source_ts_ms`, RegexRouter)에 보낸다. `product_svc` replication 권한(초기화 SQL 두 사본), 토픽·DLT·heartbeat 토픽(compose kafka-init, Helm topics). relay 가 스케줄러 모드여도 등록(e2e scheduler 모드에 등록 단계). 토픽 계약 문서(열은 추가만), AGENTS.md 토픽·키 규칙에 CDC 추가. 시나리오 16(`smoke-product-cdc.sh`, CI e2e 두 모드·k8s kind, k8s 활성 slot 6). ES 는 search-service 와 함께 4-2b 로 옮김(쓰는 쪽과 같이 들어가야 확인할 수 있음) |
| #81 | 문서: 후속 4 나머지 설계 메모(4-6절, 사용자 확인)·[ADR 0010](adr/0010-product-search-cqrs-table-cdc.md) 상품 검색 CQRS(테이블 CDC → search-service → ES). README ADR 목록 중복 줄 정리 |
| #76 | 4-4절 ③ 결제 서킷 브레이커: payment-service `CircuitBreakingPaymentGateway`(`@Primary`, Resilience4j 코어 2.3.0) 가 PG 승인만 감싼다. 최근 20건 중 10건 이상·실패(타임아웃·오류) 50% 이상이면 열림 → PG 를 부르지 않고 `PaymentGatewayUnavailableException` → 결제 서비스가 확정 실패(DECLINED, "PG unavailable (circuit open)")로 바로 응답 → Saga 즉시 보상. 30초 뒤 반열림 시험 3건(타임아웃이면 지금처럼 UNKNOWN + 보정). 처리마다 PG 를 부르기 전 `pg_approve_attempts`(V7)에 호출을 예약(calls + 1, 커밋)한다. 회로가 이번 호출을 막았을 때 예약이 이 처리 하나뿐이면 봉인(이후 어떤 처리도 PG 를 부르지 않음)하고 거절 확정, 아니면(재전달·Saga 재전송·다른 인스턴스 동시 처리) 거절 대신 UNKNOWN → 조회로 확정. 예약과 봉인은 같은 행의 조건부 갱신이라 겹치지 않음. 거절은 실패로 세지 않음. 조회·환불은 회로 밖(보정이 계속 돌아야 돈이 맞음). 지표 `payment_pg_circuit_state`. 라이브러리: Resilience4j 는 Spring Cloud CircuitBreaker 기본 구현이고 상태 머신(카운트 창·반열림 시험 수)이 검증돼 있어 직접 만들지 않음, Spring 통합 없이 코어만(설정은 우리 properties). 시나리오 15(`smoke-pg-circuit.sh`, CI e2e 마지막) |
| #74 | 4-4절 ② 멱등 기록 정리: order·inventory·point·payment 에 `IdempotencyCleanupScheduler`(1시간마다, `idempotency.cleanup.*`) → `IdempotencyCleanupService` 가 보존 기간(processed_message 30일 = 토픽 보존 7일 + DLT 재처리 여유, order Idempotency-Key 7일)이 지난 행을 오래된 것부터 1,000건씩(한 번에 최대 100배치) 지운다. `for update skip locked` 라 여러 인스턴스가 겹쳐도 서로 기다리지 않고 결과가 같다. 비즈니스 기록은 지우지 않음. order V8 `order_idempotency_keys(created_at)` 인덱스. 서비스마다 단위·Postgres 통합 테스트. 함께: 머지된 PR 번호(#49·#66·#67·#70·#71)·4-5절 완료 표시·5절 경보 전달 한계 반영(닫은 #69 내용) |
| #72 | 후속 4-1c 장바구니: order-service `cart_items`(V7, (user_id, product_id) PK, 담을 때 가격), `Cart` 애그리거트(담을 때 가격 유지, 50줄), `GET/PUT/DELETE /cart(/items/{id})`(Gateway `/api/cart/**`), 담을 때 지금 가격을 받아 남김(없는·판매 중지 422, 장애 503), 조회는 지금 가격과 비교해 `priceChanged`·장애면 담을 때 가격. 장바구니 주문 `POST /orders` + `fromCart` 는 주문 트랜잭션 안에서 주문한 줄 삭제. 화면 `/cart`(수량 변경·빼기·가격 변경 표시, 주문 폼 재사용), 상품 목록 "담기", 헤더 링크, Playwright 1개, 시나리오 14e |
| #68 | 후속 4-1b 서버 가격: order-service `PlaceOrderService`(트랜잭션 없음)가 같은 키 재요청이면 처음 주문 → 줄 검사 → `ProductCatalogPort`(RestClient, 연결·응답 2초, 재시도 없음)로 지금 가격 → 없는·판매 중지 422, 화면 가격과 다르면 409 + `currentPrices`, 같으면 `OrderService.placeOrder`(한 트랜잭션). product 장애 503(원인은 로그만). 409·422·503 에는 Idempotency-Key 를 남기지 않음. 프론트: 상품 목록·주문 폼을 `/api/products` 로, 보인 가격을 hidden 필드로 보내고 409 면 `옛 가격 → 새 가격` 안내 후 다시 누르면 새 가격. 주문 목록·상세의 상품 이름은 `?ids=` 로. 스모크 스크립트 가격을 시드 가격으로, 시나리오 14(`smoke-price-change.sh`, CI e2e). Helm order-service `PRODUCT_SERVICE_URL` |
| #65 | 후속 4-1a product-service(:8087, `product_db`): 상품 등록·수정·가격 변경·판매 중지(ADMIN, `/admin/products/**`), 가격 변경 이력 `product_price_history`(이전·새 가격, 바꾼 관리자, 시각. 가격 변경과 한 트랜잭션, 행 잠금으로 동시 변경에도 이력이 이어짐), 공개 조회(목록·상세·`?ids=` 여러 건). Flyway 시드 = 프론트 고정 상품 1~5, 새 상품은 1000 부터. Gateway `/api/products/**`(GET, 토큰 없이)·`/api/admin/products/**`, DB 계정, compose 메트릭 대상, Helm, CI(e2e·browser-e2e·k8s·release) 에 추가. 주문·화면은 아직 그대로(4-1b) |
| #64 | 문서: 후속 4-1 설계(4-5절), [ADR 0016](adr/0016-order-price-sync-query.md) 주문 가격 동기 조회 예외·409·장바구니 위치. 4-4절의 "4-1 은 동기 조회하지 않는다" 문장을 바로잡음 |
| #63 | 문서: 다음 작업 순서(후속 4-1 가격 스냅샷 → 멱등 기록 정리 → 결제 서킷 브레이커 → 후속 4 나머지)와 결정 메모(4-4절), AGENTS.md 서비스 간 동기 호출 규칙을 "상태 변경은 메시지, 조회는 읽기 모델 우선, 외부 PG 는 동기 + 결과 모름"으로 범위 정리 |
| #44, #47, #48, #50~#55, #60, #62, #66, #67, #70, #71 | 배포·관측성 보강: GHCR push·EKS ArgoCD GitOps(#44), Debezium 플러그인 다운로드 재시도(#47), trace·로그 resource 속성(#48), K-1 trace 문서(#50), relay 모드 롤링 전환 문서(#51), Alloy tail sampling(#52), docs 만 바뀐 커밋 CodeQL 건너뛰기(#53), [CI/CD 문서](ci-cd.md)(#54), Tempo 메모리 한도(#55), Kafka Connect 힙 512Mi(#60), 메트릭 수집 Alloy 로 통합·컨테이너 메모리 경보(#62) |
| #61 | DDD 후보 2: [ADR 0015](adr/0015-context-map-and-glossary.md) 컨텍스트 맵(OHS·Published Language·Conformist·ACL, 스키마만 공유) + 용어집(포인트 환불/결제 환불, 주문 취소/결제 취소 구분) + 쓰지 않기로 한 것(도메인 이벤트 객체, 이벤트 소싱, JPA Auditing·등록자/수정자 컬럼, 값 객체 공유) |
| #57~#59 | DDD 후보 1 값 객체 ②~④: inventory `ProductId`·`Quantity`, point `Points`·`UserId`, payment `Money`(PG 포트 `approve(orderId, userId, Money)`). 커맨드 값은 값 객체로 바꾸기 전에 원시 값으로 검사해 실패 응답(바로 바꾸면 예외로 무한 재시도), 값 객체 도입 전에 저장된 잘못된 거절 기록은 복원 때 건너뜀(보상 무한 재시도 방지, 회귀 테스트). payment 의 userId 는 규칙이 없어 감싸지 않음 |
| #56 | DDD 후보 1 값 객체 ① order-service: `Money`·`Points`·`Quantity`·`UserId`·`ProductId`(record, 생성 때 검증). `Order`·`OrderLine`·`OrderSaga`·`SagaAction`·`SagaCommandPort` 가 사용. 1P = 1원 환산은 `Points.toMoney()` 한 곳. DB 컬럼·메시지 계약·port.in Command·조회 DTO 는 원시 타입 그대로, 어댑터·서비스 입구에서 변환 |
| #1~#6 | 1단계: 뼈대·CI·AGENTS.md, 인프라 compose, 메시지 계약·outbox, order·inventory 기본 흐름, 시나리오 0 |
| #7~#11 | 2단계: 메시지 계약 확장, 재고 해제·확정, 포인트, 가짜 PG(장애 주입), Saga 오케스트레이터·보상, 알림, 시나리오 1·8 |
| #12 | 3-A 멱등 컨슈머 (`processed_message`), 오프셋 되감기 스크립트, 시나리오 3, ADR 0006, 스키마 호환 규칙(ADR 0005) |
| #13 | 3-B DLT 조회·재처리 CLI(`tools/dlt-replay`, `scripts/dlt.sh`), 시나리오 6, ADR 0012 |
| #14 | 이 문서 |
| #15 | 3-A 보강: 같은 메시지 동시 처리 통합 테스트 (inventory 커밋·롤백, point 커밋) |
| #16 | 이 문서에 새 세션 이어받기 안내(0절), 3-C를 두 PR로 나눔 |
| #17 | 브리프 목적 문구를 기술 중심으로 정리 |
| #18 | README 진행 상태를 3단계 기준으로 갱신 |
| #19 | 3-E에 ADR 0000 대안 비교 항목 추가 |
| #20 | 3-C-1 Debezium relay: Kafka 4.4.0, Kafka Connect + Debezium Outbox Event Router, 서비스별 커넥터·등록 스크립트, `OUTBOX_RELAY_ENABLED` 모드 전환, e2e matrix(scheduler/debezium) |
| #21 | 후속 2 범위에 프론트엔드 추가, 인증(자체 JWT·RTR)·Gateway·프론트 설계 메모 |
| #22 | 주문·결제·outbox(메시지) id 생성을 UUIDv4 → UUIDv7 (`uuid-creator`). 컬럼·메시지 계약 변경 없음, 사용자 id 는 bigint 유지 |
| #23 | 3-C-2: 시나리오 5(커넥터 중단 → 유실 0, slot WAL 적체, heartbeat)·7(relay 지연·DB 부하 측정), ADR 0004(운영 기준 Debezium, 코드 기본값 스케줄러), 커넥터 `poll.interval.ms=100`·heartbeat |
| #24 | 3-D-1: 멈춘 Saga 정리(단계 타임아웃 → 새 메시지 id로 재전송 → 정방향은 포기 후 역순 보상, 결제·보상은 계속 재전송), 시나리오 4(참여 서비스 다운), ADR 0007 |
| #25 | 3-D-2: 결제 타임아웃 보정(PG 타임아웃 → `UNKNOWN` → PG 조회로 확정), 결제 단계 포기 시 `CancelPayment`(새 상태 `CANCELLING_PAYMENT`, 응답 `PaymentCancelled`), 취소된 주문의 승인 결제 PG 환불(늦은 승인 자동 환불), 시나리오 2, ADR 0007 결제 부분 |
| #26 | 3-E 정리: 브리프 5절 진행 순서(1~3단계 = 완성, 후속 1~4), ADR 0000(왜 MSA인가, 메인 Saga 방식 대안 비교), 시나리오 3·6 CI 결과, README 아키텍처 3단계 기준 |
| #27 | 후속 1 O-1 분산 트레이싱: OTel(OTLP) → Tempo + Grafana, outbox `traceparent` 컬럼 → Kafka 헤더 → 리스너 observation(relay 두 모드 같은 방식), 리스너 span 에 orderId·메시지 타입, 시나리오 11, ADR 0013 |
| #28 | 후속 1 O-2 메트릭·경보: 서비스 `/actuator/prometheus`(Saga·결제·outbox·slot 메트릭, 자기 DB 기준), kafka-exporter(lag·DLT), Prometheus 경보 규칙 10개, Grafana 대시보드, 시나리오 12, ADR 0013 메트릭·경보 부분 |
| #29 | Spring Boot 4.1.2 → 4.2.0 (Kafka 클라이언트 4.4.0 = 브로커와 같은 버전, spring-kafka 4.2), Gradle 9.9.2. 후속 2 Gateway에 쓸 Spring Cloud 2026.0(Gateway 5.1)이 Boot 4.2 기준이라 먼저 올림. 시나리오 12 CI 결과 |
| #30 | 후속 2 A-1 auth-service: 회원가입·로그인(BCrypt, 아이디별 5회 실패 잠금), access token JWT RS256 + JWKS, refresh token `familyId.secret` 회전(Redis Lua compare-and-set)·동시 refresh 유예·재사용 탐지 시 family 폐기, 로그아웃·전체 로그아웃·로그인 기기 관리, Redis(6380), 시나리오 9(인증 부분), ADR 0008 |
| #31 | 후속 2 A-2: Spring Cloud Gateway(:8000, WebFlux, 라우팅·JWT 1차 검증·`/api/admin/**` ADMIN·사용자별 rate limit), 다섯 서비스 resource server(`X-User-Id` → JWT `sub`, `@CurrentUserId`), auth-service 개발용 시드 사용자, 스크립트 토큰화(`scripts/lib/auth.sh`), 시나리오 9 Gateway·소유권 부분(`smoke-gateway.sh`), 빌드 설정 분리(`boot-app-conventions`) |
| #32 | 문서: 후속 2 남은 계획(A-3 백엔드 보강 목록, F-1 템플릿 가져오기 결정·프론트엔드 준비 메모), 시나리오 9 CI 결과(PR #31) |
| #33 | 후속 2 A-3-1: 내 주문 목록 `GET /orders`·내 결제 목록 `GET /payments`(커서 페이징, DTO 직접 조회, 인덱스 `(user_id, id)`), 주문 `Idempotency-Key`(`order_idempotency_keys` 선점, 같은 키 = 처음 주문 200, 다른 본문 422), 시나리오 10(`smoke-idempotency.sh`, CI 두 모드) |
| #34 | 후속 2 A-3-2: auth-service outbox(V2) → `auth.events` `UserRegistered`(키 userId) → point-service `AuthEventsListener` 가 멱등하게 계정 생성(가입 축하 1,000P, `processed_message` + `on conflict (user_id) do nothing`), Debezium `auth-outbox` 커넥터·`auth_svc` replication, 시나리오 13(`smoke-signup-points.sh`, CI 두 모드), 시나리오 10 CI 결과(PR #33) |
| #35 | 후속 2 F-1a: 템플릿 `frontend/` 가져오기(items 예시·OpenAPI 생성 제거), 로그인·회원가입·로그아웃(Server Action), Next 서버가 토큰을 httpOnly 쿠키(`cs_access`·`cs_refresh`)로, `src/proxy.ts` 가 refresh(single-flight), 내 포인트 홈, CI `frontend`, Playwright 로컬 e2e, ADR 0011, 시나리오 13 CI 결과(PR #34). Codex 반영: Gateway 가 믿는 프록시(BFF)의 `X-Forwarded-For` 로 `/auth` rate limit(`ClientIpResolver`), 로그인 뒤 이동 경로 open redirect 강화 |
| #36 | 후속 2 F-1b: 홈 상품 1~5(고정 가격, 재고 조회), 주문하기(폼을 열 때 정한 `Idempotency-Key`), 내 주문(커서), 주문 상세(Saga 단계·기록, 진행 중 1초 갱신), Playwright 주문 시나리오 5개(`workers: 1`) |
| #37 | 문서: F-1b 완료, F-2 시작 메모(화면별 API 유무·PR 나누기·로컬 실행), DDD 점검과 후속 후보 |
| #49 | release 멀티 아키텍처: 이미지 10개(서비스 8 + 화면 + Connect)를 amd64·arm64 네이티브 러너에서 빌드해 `<커밋>` 하나로 묶음(`manifest` 잡), 두 아키텍처 확인 뒤 `release/eks` 이동, ADR 0014 멀티 아키텍처 절 |
| #46 | 후속 1 보강 O-3 k8s: 차트 `templates/observability.yaml`(alloy·tempo·loki·prometheus·kafka-exporter·grafana, 설정은 `files/observability` = infra 사본, CI diff), 서비스 trace·로그 export 켬, port-forward 에 Grafana 3030·Tempo 3210·Loki 3110·Prometheus 9091, CI kind 에서 시나리오 11·Prometheus 대상 확인, ADR 0014 관측성 절 |
| #45 | 후속 1 보강 O-3 로그·수집기: 서비스 trace·로그 → OTLP → Alloy → Tempo·Loki, Logback OpenTelemetry appender(서비스마다 `OpenTelemetryLoggingConfig`), Grafana span ↔ 로그 링크, order-service Saga 진행 로그, 시나리오 11c, ADR 0013 로그 절. k8s 는 로그 export 끔 |
| #42 | 후속 3 K-3 (후속 3 마지막): ArgoCD app-of-apps(`deploy/argocd`, root 하나 → Strimzi·Envoy Gateway·commerce-saga, revision 하나로 같은 커밋), edge = Gateway API(`Gateway`·`HTTPRoute`, Envoy Gateway, 화면만 공개), `scripts/k8s-argocd.sh`, CI `k8s` 의 `argocd` 잡(PR 커밋 sync → Synced·Healthy, edge 로 화면, 시나리오 0·1), ADR 0014 K-3 |
| #41 | 후속 3 K-2: Connect 이미지(`deploy/docker/connect.Dockerfile`, Strimzi Kafka + Debezium Postgres), 차트 `debezium.enabled`(KafkaConnect 하나 + 서비스별 KafkaConnector 5개, heartbeat 토픽, 서비스 스케줄러 relay 끔), CI 에서 커넥터 Ready·outbox 비어 있음·활성 slot 5개 확인 |
| #40 | 후속 3 K-1: 공용 서비스 이미지(`deploy/docker/service.Dockerfile`), Helm 차트 `deploy/helm/commerce-saga`(Postgres·Redis StatefulSet, Strimzi Kafka 4.3.2·KafkaTopic, 서비스 7개, 화면), `scripts/k8s-deploy.sh`·`k8s-port-forward.sh`, CI `k8s`(kind 배포 + 시나리오 0·1·9·10) |
| #39 | 후속 2 F-2b (후속 2 마지막): 로그인 기기 관리 `/sessions`(다른 기기·모든 기기 로그아웃), 관리자 `/admin`(ADMIN 만, 결제 장애 주입, DLT 안내), 헤더 메뉴(관리자는 토큰 roles 로 표시만), CI `browser-e2e`(서비스 7개 + `next start` + Playwright 13개), README 후속 2 완료 |
| #38 | 후속 2 F-2a: point-service 포인트 내역 `GET /points/me/history`(주문 사용 + 지급 기록 `point_grants`, 커서 = UUIDv7 id 하나), 가입 축하 지급 기록, 화면 `/points`·`/payments`·`/notifications`, 시나리오 13d, Playwright 내역 시나리오 2개 |

CI(`e2e`)가 매 PR마다 인프라 + 서비스를 실제로 띄워 시나리오 0·1·2·3·4·6·8·9(인증·Gateway·IDOR)·10·11·12·13을 relay 두 모드(scheduler / debezium)에서 자동으로 돈다. debezium 모드는 시나리오 5도 돌고, 두 모드 모두 끝에 시나리오 7 측정값을 로그로 남긴다.

멱등 선점 원리(3-A 보강에서 테스트로 증명): 트랜잭션 첫 줄의 `insert ... on conflict (message_id) do nothing`이 선점 역할을 한다. 늦은 쪽은 앞 트랜잭션이 끝날 때까지 PK 인덱스에서 기다렸다가, 앞이 커밋하면 0건(건너뜀), 롤백하면 1건(이어받아 처리). 테스트는 앞 트랜잭션을 커밋 직전에 멈춰 두고 늦은 쪽이 실제로 끝나지 않고 기다리는지까지 확인한다.

## 4. 3단계 작업 기록

### 3-C. Debezium relay

PR 두 개로 나눴다. 3-C-1(relay 교체, PR #20), 3-C-2(시나리오·ADR) 모두 완료.

**3-C-1에서 한 것 (결정·확인 사항)**
- Kafka 4.3.2 → 4.4.0: compose(kafka, kafka-init), 서비스·`tools/dlt-replay` Testcontainers, Kafka Connect를 한 버전으로. Dependabot PR #3은 이 PR 머지 후 닫는다
- Kafka Connect: Debezium 공식 이미지 대신 **`apache/kafka:4.4.0` + Debezium 3.7.1 Postgres 플러그인**(Maven Central, sha512 검증)으로 직접 빌드 (`infra/connect/Dockerfile`). Connect 런타임이 브로커와 같은 버전이 된다. 브로커를 올릴 때 이 FROM도 같이 올린다. 호스트 포트 8088(8083은 point-service)
- 커넥터: 서비스마다 하나(`infra/connect/<서비스>-outbox.json`, order·inventory·point·payment). slot `<서비스>_outbox_slot`, publication `<서비스>_outbox_pub`(filtered, outbox 테이블만). DB 비밀번호는 `${env:...}`(EnvVarConfigProvider)로 Connect 컨테이너 환경 변수에서 읽는다
- replication 권한: `infra/postgres/init`에서 서비스 계정에 `alter role … with replication` (up 때마다 다시 적용, 멱등). 접속 DB가 자기 DB로만 허용돼 다른 서비스 WAL은 못 읽는다
- 모드 전환: `outbox.relay.enabled`(`OUTBOX_RELAY_ENABLED`). false면 스케줄러가 꺼지고 `OutboxWriter`가 **같은 트랜잭션에서 넣고 바로 지운다**. Debezium은 WAL의 INSERT를 발행하고 DELETE는 Event Router가 버린다. 롤백되면 WAL에도 없다 (`OutboxWriterIntegrationTest`가 test_decoding slot으로 확인)
- 헤더: Connect 헤더 변환기를 `SimpleHeaderConverter`로 고정해 `id`·`type`이 **따옴표 없는 문자열**로 나간다(로컬에서 kafka-console-consumer로 확인). 그래서 컨슈머 코드는 그대로다. `JsonConverter`로 두면 `"\"…\""`가 되어 `type` 매칭까지 깨지므로 바꾸지 않는다. Debezium이 `__debezium.context.*` 헤더를 더 붙이지만 컨슈머는 무시한다
- `snapshot.mode`: 처음에는 `initial`이었으나 메시지를 잃을 수 있어 `no_data`로 바꿨다(2026-12-26, ADR 0004 위험 5). 커넥터를 만들기 전에 outbox에 남은 행은 스케줄러가 보낸다
- e2e matrix `saga (scheduler)` / `saga (debezium)`: 같은 시나리오 0·1·3·6·8 + IDOR. debezium 모드는 끝에 outbox 0행 + 커넥터 RUNNING + slot 활성을 확인해 스케줄러가 아니라 Debezium이 발행했음을 보인다

**3-C-2에서 한 것 (결정·확인 사항)**
- 시나리오 5 (`scripts/smoke-connector-outage.sh`, CI debezium 모드): 커넥터 네 개 `stop` → 주문 5건은 `PENDING`, outbox 0행(메시지는 WAL에만), slot `active=f`·적체 증가 → `resume` 후 5건 `COMPLETED`, 포인트·재고 정확히 한 번 반영, 적체 감소
- heartbeat: `heartbeat.interval.ms=10000` + `heartbeat.action.query`로 `pg_logical_emit_message` (테이블·publication 변경 없음), 메시지는 `message.prefix.exclude.list=heartbeat`로 발행 안 함. heartbeat 토픽 `__debezium-heartbeat.<커넥터>`는 `kafka-init`이 만든다. 확인: 다른 DB에 WAL 20 MB를 만들면 모든 slot 적체가 21 MB → heartbeat 켠 커넥터만 20초 안에 96 B
- 시나리오 7 (`scripts/measure-relay.sh`, CI 두 모드): k6 대신 bash + curl. 지연은 서버 시각 `orders.updated_at − created_at`. 진행 중 Saga 최대 5건으로 묶음 단위 투입, 통계 반영 대기 11초(Codex 지적 반영). 로컬 p50/p95 스케줄러 776/1271ms, Debezium(poll 100ms) 811/922ms, Debezium(poll 500ms 기본) 2449/3656ms. 유휴 커밋 19.6/s vs 0.8/s, 유휴 outbox 스캔 574 vs 0 (30초), 주문당 커밋은 같음(CI 16.2 vs 16.1). CI p50/p95 스케줄러 1106/2277ms vs Debezium 821/1115ms. 핵심 차이는 지연이 아니라 유휴 폴링 비용과 꼬리 지연
- 커넥터 `poll.interval.ms=100`: 기본 500ms로는 Debezium이 스케줄러보다 느렸다
- ADR 0004: 운영 기준은 Debezium. 당시 코드 기본값은 스케줄러였고 #354 에서 Debezium 으로 바꿨다
- 로컬에서 겪은 것: 3-C-1 테스트로 넣은 `aggregatetype='x'` 행 하나 때문에 order 커넥터가 약 2.5시간 동안 아무것도 발행하지 못했는데 상태는 `RUNNING`이었다(Connect 프로듀서 `max.block.ms` 무한, 브로커 자동 생성 꺼짐). ADR 0004 위험 2. slot 적체 경보(`ReplicationSlotLag`, 후속 1 O-2)로 잡는다
- UUIDv7 주문 id는 앞 8자리(시각)가 같다. 로그에서 주문을 구분할 때는 뒤쪽을 본다

### 3-D. 타임아웃·장애 복구

PR 두 개로 나눴다. 3-D-1(멈춘 Saga 정리, 시나리오 4, ADR 0007, PR #24), 3-D-2(결제 타임아웃 보정, 시나리오 2) 모두 완료.

**3-D-1에서 한 것 (결정·확인 사항)**
- order-service 단계 타임아웃 `saga.timeout.*` (기본 `step-timeout=30s`, `max-resends=3`, `scan-interval=5s`, 환경 변수 `SAGA_STEP_TIMEOUT` 등). 판단은 도메인 `OrderSaga.onTimeout`, 실행은 `SagaTimeoutService`, 주기 실행은 `adapter.in.scheduler.SagaTimeoutScheduler`(Debezium 모드에서도 돌도록 `@EnableScheduling`을 따로 켬)
- 재전송은 **새 메시지 id**(같은 id면 `processed_message`로 건너뛰어 응답도 안 옴). 참여 서비스는 주문별 기록으로 처음 결과를 다시 응답한다
- 정방향(재고 예약·포인트 차감)은 `max-resends` 넘으면 **반영됐다고 보고** 역순 보상. 포인트 단계에서 포기하면 `pointUsed`와 무관하게 환불부터. 결제(`PAYING`)와 보상 단계는 포기하지 않고 계속 재전송
- 스캔은 잠그지 않고 id만 읽고, Saga마다 행 락 후 `updatedAt`으로 다시 판단 → 응답과 겹치거나 인스턴스가 여럿이어도 한 번만 처리 (`SagaTimeoutServiceTest`)
- Flyway `V4__saga_timeout.sql`: `order_sagas.step_resends`, 진행 중 Saga 부분 인덱스 `(updated_at) where state not in ('COMPLETED','CANCELLED')`
- 시나리오 4 (`scripts/smoke-service-down.sh`, CI 두 모드): point-service를 `pkill`로 내리고 `java -jar`로 올린다. 4a 짧은 장애 → 재전송 후 `COMPLETED`, 포인트 한 번만 차감 / 4b 긴 장애 → 포기 → `REFUNDING_POINT` → 복구 후 밀린 `UsePoint` → `RefundPoint` 순으로 처리되어 `CANCELLED`, 포인트·재고 원복
- CI e2e는 order-service를 `SAGA_STEP_TIMEOUT=10s`, `SAGA_MAX_RESENDS=3`, `SAGA_TIMEOUT_SCAN_INTERVAL=1s`로 띄운다. 시나리오 5(커넥터 중단 약 20초)는 포기(약 40초) 전에 재개된다. 시나리오 7 유휴 커밋에는 이 스캔(1초에 한 번, order_db)이 더해진다
- 발견: 프로세스를 강제 종료하면 Kafka가 그 컨슈머를 `session.timeout.ms`(45초) 뒤에야 빼서, 다시 뜬 인스턴스가 파티션을 늦게 받는다(로컬 26초). 그사이 재전송을 다 쓰면 복구될 장애도 보상으로 끝난다. `step-timeout × (max-resends+1)`은 재기동 + 45초보다 길게 (ADR 0007, 시나리오 4 문서)

**3-D-2에서 한 것 (결정·확인 사항)**
- payment-service: PG 클라이언트 타임아웃(`fake-pg.client-timeout`, `PG_CLIENT_TIMEOUT`, 기본 3초)을 넘으면 결제를 `UNKNOWN`으로 기록하고 **응답하지 않는다**. 결제 보정(`PaymentReconcileService`, `payment.reconcile.*`, 기본 2초 주기)이 PG 조회로 승인·거절을 확정한 뒤 그때 응답한다. 거래가 `not-found-after`(기본 2분) 동안 없으면 거절로 확정한다
- 가짜 PG: 승인을 PG 쪽 스레드(가상 스레드)에서 처리해 클라이언트가 타임아웃으로 포기해도 계속 진행된다(`DELAY`). `inquire`·`refund` 추가, 원장 `refunded` 컬럼
- order-service: `PAYING`은 `max-payment-resends`(기본 10, `SAGA_PAYMENT_MAX_RESENDS`)까지 `Pay`를 다시 묻고, 넘으면 `CANCELLING_PAYMENT` → `CancelPayment`. `PaymentCancelled`를 받으면 포인트 환불 → 재고 해제 → `CANCELLED`(사유는 결제 타임아웃). 이 상태에서 늦게 온 승인·거절은 무시한다. 도메인 정책 값 객체 `SagaTimeoutPolicy`
- payment-service `CancelPayment`: PG를 부르지 않고 취소 요청만 기록하고 바로 응답한다. 결제가 없으면 `CANCELLED`를 남겨 늦게 온 `Pay`를 막는다. "취소 요청 + 승인"(처음부터 승인, 또는 `UNKNOWN`이었다가 늦게 승인 확인)은 보정 작업이 PG 환불 → `REFUNDED`로 바꾼다. 승인 응답은 보내지 않는다
- 메시지 계약 추가만: `CancelPayment`(payment.command), `PaymentCancelled`(payment.reply). 배포는 order-service 먼저(payment.reply의 모르는 타입은 DLT)
- Flyway payment `V4__payment_timeout.sql`: `payments.cancel_requested`·`updated_at`, 보정 대상 부분 인덱스, `fake_pg_transactions.refunded`. 결제 상태에 `UNKNOWN`·`CANCELLED`·`REFUNDED` 추가
- 시나리오 2 (`scripts/smoke-payment-timeout.sh`, CI 두 모드): 2a PG 지연 6초(> 클라이언트 3초) → `UNKNOWN` → 조회로 승인 → `COMPLETED` / 2b PG 지연 45초(> Saga 결제 대기 약 30초) → 결제 취소·포인트 환불·재고 해제 → `CANCELLED` → PG 늦은 승인 → 자동 환불(`REFUNDED`, 원장 `refunded=true`)
- CI e2e는 `SAGA_PAYMENT_MAX_RESENDS=2`, `PAYMENT_RECONCILE_INTERVAL=1s`를 더 둔다. 시나리오 7 유휴 커밋에 결제 보정 조회(1초에 한 번, payment_db)도 더해진다

### 3-E. 정리 후 `v0.3-reliability` 태그 (완료)
- 브리프 5절을 합의된 순서로 수정 (1~3단계 = 완성, 후속 1~4 표). 브리프의 다른 절도 옛 단계 번호(4·5·6단계)를 후속 번호로, 실패 처리(retry 토픽 → 제자리 재시도 + DLT), 시나리오 7 측정 도구(k6 → bash + curl)를 실제와 맞춤
- ADR 0000 "왜 MSA인가": 이 규모는 모놀리스로 충분하지만 분산 정합성을 검증하려고 나눴다. 메인 Saga 방식 대안 비교(① 동기 API 오케스트레이션 + 대사 배치 ② Temporal 같은 워크플로 엔진 ③ 순수 코레오그래피 vs Kafka 커맨드/응답 오케스트레이션). 머지된 ADR 0003은 고치지 않음
- 시나리오 3·6 문서의 CI 결과를 PR #12(run `45033520460`)·#13(run `45035791683`)의 e2e 로그로 채움
- README 아키텍처를 3단계 기준으로(relay 두 모드, 단계 타임아웃, `CancelPayment`·결제 보정, DLT), ADR 목록에 0000
- PR #26 머지 커밋(`a7ed503`)에 `v0.3-reliability` 태그를 붙였다

## 4-1. 후속 1. 관측성 (완료)

범위는 2026-11-23 사용자와 정했다: **트레이싱 + 메트릭·경보 둘 다**. PR은 둘로 나눈다. 작업은 한 곳(이 세션 또는 이어받은 한 PC)에서만 한다(같은 브랜치·이 문서를 두 곳에서 고치면 충돌).

**O-1 분산 트레이싱 (PR #27) 에서 한 것 (결정·확인 사항)**
- 서비스 공통: `spring-boot-starter-opentelemetry`(build-logic service-conventions). OTLP HTTP로 Tempo에 보낸다(`OTLP_TRACING_ENDPOINT`, 기본 `http://localhost:4328/v1/traces`), 샘플링 1.0(`TRACING_SAMPLING_PROBABILITY`). starter가 가져오는 OTLP 메트릭 export는 끔(O-2는 Prometheus가 긁는 방식)
- **outbox를 거쳐도 trace가 이어지게**: `outbox.traceparent` 컬럼(Flyway order·inventory·payment V5, point V4) ← `OutboxWriter`가 넣는 시점의 현재 span(`OutboxTraceContext`, Micrometer Tracing 있을 때만) → 스케줄러 relay가 헤더 `traceparent`로, Debezium은 Event Router `additional.placement`에 `traceparent:header:traceparent` → 받는 쪽 `spring.kafka.listener.observation-enabled=true`가 이어받음. relay는 span을 만들지 않는다
- **KafkaTemplate observation은 켜지 않는다**(켜면 relay 문맥으로 `traceparent`를 덮어써 끊김)
- 리스너 span에 `messaging.kafka.message.key`(orderId)·`messaging.message.type`(`MessageTracingConvention`, libs/outbox 자동 설정). Tempo에서 `{ span.messaging.kafka.message.key = "<orderId>" }`로 주문의 trace를 찾는다
- 인프라: `grafana/tempo:2.10.10`(단일 바이너리, 로컬 디스크, 컨테이너 내리면 사라짐) + `grafana/grafana:13.2.6`(익명 Admin, Tempo 데이터 소스 프로비저닝). 호스트 포트 Tempo API **3210**, OTLP **4328**, Grafana 3000(F-2b 뒤 3030) (이 PC에 다른 관측성 스택이 3200·4318을 쓰고 있어 비킴). Tempo 이미지는 셸·wget이 없어 healthcheck 없음 → CI는 `/ready`를 curl로 기다림. Tempo 3.x는 구조가 바뀌어(설정 미확인) 2.10을 씀
- 시나리오 11 (`scripts/smoke-tracing.sh`, CI 두 모드, 시나리오 2 다음): 요청에 traceparent를 넣고 정상 주문 = span 9개·서비스 5개 + 주문 id 검색으로 같은 trace, 결제 실패 = 보상까지 한 trace. 로컬 Debezium 모드 PASS
- 배포 순서: 서비스(마이그레이션) 먼저, 커넥터 설정 나중(`table.field.additional.missing=error`라 컬럼이 없으면 커넥터 실패). 로컬에서 커넥터 재등록 직후 첫 주문은 재시작 때문에 10초 넘게 걸려 타임아웃 재전송이 한 번 났다
- 한계: 단계 타임아웃 재전송·결제 보정 후 응답·traceparent 없는 예전 메시지는 새 trace로 시작(주문 id 검색으로는 모임). JDBC span 없음 → 재전송·보정은 후속 10(ADR 0022), JDBC span 은 후속 17(ADR 0029)에서 해소

**O-3 로그·수집기 (PR #45·#46, 2026-11-24 사용자 요청: "Alloy 쓰는 걸로, Loki 빠져 있는 거 다") 에서 한 것 (결정·확인 사항)**
- 수집기 `grafana/alloy:v1.21.3`: 서비스가 trace·로그를 OTLP 로 보내면 trace → Tempo, 로그 → Loki (`infra/alloy/config.alloy`). 호스트 OTLP **4328** 을 Tempo 에서 Alloy 로 옮김(서비스 기본값 그대로), Alloy UI **12346**. 메트릭은 Alloy 를 거치지 않고 Prometheus 가 그대로 긁는다(pull, 경보 규칙이 Prometheus 에 있음)
- 로그 저장소 `grafana/loki:3.7.9`(단일 바이너리, 로컬 디스크, tsdb·v13, structured metadata), 호스트 **3110**. Loki·Alloy 이미지도 healthcheck 도구가 없어 CI 가 `/ready`·`/-/ready` 를 curl 로 기다림
- 로그 보내는 법은 OTLP(파일·stdout 수집 아님): 로컬·CI 서비스가 호스트에서 `java -jar` 로 돌아서. Boot 4.2 는 OTLP 로그 exporter 까지만 만들고 appender 가 없어 `opentelemetry-logback-appender-1.0:2.33.1-alpha`(boot-app-conventions) + 서비스마다 `OpenTelemetryLoggingConfig`(기동 후 root logger 에 붙임, 컨텍스트 닫히면 뗌). 설정 `management.opentelemetry.logging.export.otlp.endpoint`(`OTLP_LOGGING_ENDPOINT`, 기본 `http://localhost:4328/v1/logs`), `management.logging.export.enabled`(`OTLP_LOGGING_EXPORT_ENABLED`, Helm 은 false)
- Grafana: Tempo `tracesToLogsV2`(span → `{service_name="…"} | trace_id="…"`), Loki `derivedFields`(로그의 `trace_id` → Tempo). 로컬에서 span "Related logs" → Loki 창 확인
- order-service 가 Saga 전이마다 `Saga 진행: <응답> -> <상태> (orderId=…)` INFO. 결제 거절은 payment-service 가 로그를 남기지 않아 11c 근거로 씀
- 시나리오 11c: 결제 실패 trace id 로 Loki 에서 order·notification 로그. 로컬 Debezium 모드 PASS
- k8s: 다음 PR(관측성 k8s)에서 차트에 같은 구성을 붙였다

**O-2 메트릭·경보 (PR #28) 에서 한 것 (결정·확인 사항)**
- 서비스: `micrometer-registry-prometheus`(service-conventions) + actuator `prometheus` 노출. 서비스 메트릭은 이름 앞에 `commerce_`
  - order-service `SagaMetrics`: `commerce_saga_active{state,phase}`, `commerce_saga_oldest_active_age_seconds{state,phase}`(시작 후 나이), `commerce_saga_timeout_resends_total`, `commerce_saga_timeout_give_ups_total`
  - payment-service `PaymentMetrics`: `commerce_payment_unknown`, `..._oldest_unknown_age_seconds`(**`created_at`부터**: `updated_at`부터 재면 `CancelPayment`가 나이를 0으로 되돌려 경보가 안 울렸다, 시나리오 12에서 발견), `commerce_payment_refund_pending`, `..._oldest_refund_pending_age_seconds`(취소 요청 시각부터)
  - libs/outbox `OutboxMetrics`(자동 설정, 네 서비스): `commerce_outbox_pending_rows`, `..._oldest_pending_age_seconds`, `commerce_outbox_replication_slot_lag_bytes`(자기 DB slot만)
  - 헥사고날 그대로: `adapter.in.metrics`(MeterBinder) → `port.in` `Get*StatsUseCase` → `port.out` `Load*StatsPort` → 영속성 어댑터(JdbcClient 집계, 부분 인덱스와 같은 조건). 스크레이프마다 조회, 2초 캐시
- 인프라: `prom/prometheus:v3.15.1`(호스트 **9091**, 이 PC에 다른 Prometheus가 9090), `danielqsj/kafka-exporter:v1.11.0`(lag·DLT 끝 오프셋, Connect 그룹은 해석 못 해 오류 로그만), Grafana에 Prometheus 데이터 소스 + 대시보드 `commerce-saga` 프로비저닝. 서비스는 `host.docker.internal`(`extra_hosts: host-gateway`)로 긁음. relay 지연 히스토그램은 하지 않음(시나리오 7 측정으로 충분)
- 경보 규칙 10개(`infra/prometheus/rules/commerce.yml`, `promtool check rules` 통과): ServiceDown, SagaStuck, SagaCompensationStuck, SagaTimeoutGiveUp, PaymentResultUnknown, PaymentRefundPending, DeadLetterMessage, ConsumerLagHigh, OutboxBacklog, ReplicationSlotLag. 문턱값은 시연용으로 짧고 운영 값은 ADR 0013 표. Alertmanager(전달)는 두지 않음
- 시나리오 12 (`scripts/smoke-alerts.sh`, CI 두 모드, 시나리오 11 다음): 12a 깨진 메시지 → `payment.command.DLT` → `DeadLetterMessage`, 12b PG 지연 45초 → `SagaTimeoutGiveUp`·`PaymentResultUnknown` firing → 환불 후 해제. 경보가 이미 firing 중일 수 있어 메트릭 값 증가도 함께 확인. 로컬 Debezium 모드 PASS
- 테스트: `SagaStatsPersistenceAdapterTest`, `PaymentStatsPersistenceAdapterTest`, `OutboxWriterIntegrationTest`(OutboxMetrics)

### 후속 2 진행 (2026-11-23 사용자 합의: A-1·A-2·F-1·F-2, 이후 A-3 추가 제안)

| 순서 | PR | 상태 |
|---|---|---|
| 0 | Spring Boot 4.1.2 → 4.2.0 (Spring Cloud 2026.0 = Gateway 5.1 이 Boot 4.2 기준, 4.1 에 맞는 릴리스 없음) | 완료 PR #29 |
| A-1 | auth-service: 회원·로그인·JWT 발급·JWKS·refresh 회전·기기 관리, Redis, ADR 0008, 시나리오 9(인증) | 완료 PR #30 |
| A-2 | Spring Cloud Gateway(라우팅, JWT 1차 검증, `/api/admin/**` = ADMIN, 사용자별 rate limit) + 각 서비스 resource server(`X-User-Id` → JWT `sub`), 시나리오 9 IDOR 부분, e2e 스크립트를 로그인 토큰으로 | 완료 PR #31 |
| A-3-1 | order·payment 조회 보강: 내 주문 목록, 내 결제 목록, 주문 `Idempotency-Key`(브리프 시나리오 10, 문서·스크립트·CI) | 완료 PR #33 |
| A-3-2 | 가입 → 포인트 계정: auth-service outbox(`UserRegistered`, `auth.events`) → point-service 멱등 계정 생성(가입 축하 포인트), Debezium 커넥터 포함 | 완료 PR #34 |
| F-1a | Next.js 기본 구성(템플릿 가져오기, ADR 0011) + 로그인·회원가입·로그아웃·세션 refresh, CI `frontend` | 완료 PR #35 |
| F-1b | 상품 목록(고정 1~5), 주문 생성(Idempotency-Key), 내 주문 목록, 주문 상세(Saga 단계 타임라인·보상 경로) | 완료 PR #36 |
| F-2a | 포인트 내역 API(point-service) + 포인트·결제 내역·알림 화면 | 완료 PR #38 |
| F-2b | 로그인 기기 관리 + 관리자(결제 장애 주입. DLT 는 화면 없이 안내, 준비 메모 #6) + 브라우저 e2e CI + 후속 2 마무리 | PR #39 (후속 2 끝) |

**A-1 auth-service (PR #30) 에서 한 것 (결정·확인 사항)**
- 새 서비스 `services/auth-service` (8086, `auth_db`/`auth_svc`, Redis 6380). 헥사고날 그대로, 기능 패키지 `auth` 하나. Kafka·outbox 없음(다른 서비스와 메시지를 주고받지 않음)
- API: `POST /auth/signup`·`login`·`refresh`·`logout`·`logout-all`, `GET /auth/sessions`, `DELETE /auth/sessions/{id}`, `GET /.well-known/jwks.json`. 기기 관리·전체 로그아웃은 auth-service 자신의 공개키로 access token 을 검증(Spring Security resource server)
- access token: RS256 15분, `iss`·`sub`·`roles`·`kid`. 서명 키 `AUTH_JWT_PRIVATE_KEY_LOCATION`(PKCS#8 PEM) + `AUTH_JWT_KEY_ID`, 비우면 기동 때 임시 키(로컬·CI). 키 교체는 `auth.jwt.retired-keys` 로 이전 공개키를 JWKS 에 남김
- refresh token: `familyId.secret`(UUIDv4 + 32바이트 base64url), httpOnly·Secure·SameSite=Lax·Path=/auth 쿠키로만. Redis 에는 secret SHA-256 해시만. 회전은 Lua compare-and-set, 동시 refresh 유예(기본 20s)는 **access token 만 주고 쿠키는 그대로**(메모의 "같은 새 토큰 다시 주기"는 새 secret 원문을 서버에 둬야 해서 바꿈). 유예 뒤 옛 secret 은 재사용 탐지 → 그 family 삭제(브리프의 "전체 세션 폐기"를 그 기기로 좁힘, ADR 0008)
- 수명: sliding 14일(쓸 때마다 연장), 절대 30일. 역할·정지 여부는 refresh 마다 DB 에서 다시 읽음
- 로그인: BCrypt, 비밀번호 8~64자·72바이트 이하, 아이디 영문 소문자·숫자·밑줄 4~30자(대소문자 무시). 없는 아이디도 더미 해시 비교. 아이디별 15분 안 5회 실패 → 15분 `429` + `Retry-After`
- (A-1 당시) 시드 사용자는 두지 않았다 → A-2 에서 개발용 시드를 더함. 가입하면 id 1 부터 나와 포인트 시드(사용자 1~4)와 맞는다. 관리자(ADMIN) 계정 만드는 법과 e2e 의 로그인 사용자는 A-2 에서 정한다
- 테스트 68개: `RefreshFamilyTest`, `RefreshTokenTest`, `UserTest`, `AuthServiceTest`(인메모리 포트), `AuthControllerTest`(쿠키 속성), `AuthIntegrationTest`(Postgres + Redis, JWKS 서명 검증, 동시 refresh 8개 → 회전 1번), ArchUnit
- 시나리오 9 인증 부분 `scripts/smoke-auth.sh` (CI 두 모드, 서비스 기동 직후, `AUTH_REFRESH_GRACE=2s`). 로컬 PASS. Prometheus 가 auth-service(8086)도 긁는다(`ServiceDown` 대상)

**A-2 Gateway·서비스 JWT 검증 (PR #31) 에서 한 것 (결정·확인 사항)**
- `services/gateway` (8000, 이 PC는 8080을 다른 앱이 씀): Spring Cloud Gateway 2026.0(Gateway 5.1) **WebFlux**. `RedisRateLimiter`가 리액티브 쪽이라 이렇게 했다. 빌드 설정은 `commerce.boot-app-conventions`(관측성·JWT 검증·테스트 공통)와 `commerce.service-conventions`(서블릿 + validation)로 나눴다
- 라우팅: `/auth/**`·JWKS → auth-service(토큰 없이), `/api/{orders,stocks,points,payments,notifications}/**` → 각 서비스(`StripPrefix=1`), `/api/admin/payment-faults` → payment `/admin/payment-faults`(ADMIN). 나머지 경로는 거부. 들어온 `X-User-Id`는 지운다
- rate limit: `/api/**`는 사용자(sub)별 초당 20·버스트 40, `/auth/**`는 IP별 초당 5·버스트 20(`GATEWAY_*` 환경 변수). IP는 TCP 주소(XFF 안 믿음)
- 서비스 다섯 개 모두 resource server(같은 JWKS·issuer, `roles` → `ROLE_*`). `@CurrentUserId long userId` = `@AuthenticationPrincipal`의 `sub`. `UserIdHeader` 삭제. 서비스마다 `SecurityConfig`(actuator만 열고, inventory는 `GET /stocks/**`도 열고, `/admin/**` = ADMIN). 공유 모듈로 빼지 않음(서비스 간 모듈 공유 금지)
- CSRF: 끄지 않고 "쿠키가 실린 상태 변경 요청"에만 검사(Gateway는 `/auth/**` 제외, auth-service가 직접 막음). CodeQL의 CSRF 경고를 피하려는 것이 아니라 Bearer 전용 API의 실제 위협 모델
- 개발용 시드 사용자: auth-service `db/dev-seed/R__dev_seed_users.sql`(repeatable). `user1`~`user4` = id 1~4(포인트 시드와 같은 id), `admin` = 100, 비밀번호 `local-dev-pass`. 가입 id는 1000부터. 운영은 `AUTH_FLYWAY_LOCATIONS=classpath:db/migration`. 로컬 `auth_db`에 A-1 때 가입한 사용자가 있으면 id가 겹쳐 시드가 건너뛰어지므로 `drop database auth_db` 후 다시 띄운다 (ADR 0018 이후: id 는 고정 UUID `01900000-0000-7000-8001-…`, 가입 id 는 UUIDv7. V3 는 지웠다)
- 스크립트: `scripts/lib/auth.sh`(`-H "$(auth 1)"`, 관리자 `auth 100`, 토큰 10분 파일 캐시 `TOKEN_CACHE_DIR`). 기존 시나리오 스크립트 9개를 모두 토큰으로 바꿨다(서비스 URL 직접 호출은 그대로). auth-service를 다시 띄우면(임시 키) 캐시를 지운다
- 시나리오 9f~9i `scripts/smoke-gateway.sh`(CI 두 모드, smoke-saga 다음, `GATEWAY_USER_RATE=5 GATEWAY_USER_BURST=10`). 로컬 Debezium 모드에서 smoke-gateway·smoke-saga·smoke-auth·smoke-tracing PASS
- 테스트: `GatewayRoutingTest` 6개(JDK HttpServer가 서비스·JWKS 흉내, Redis Testcontainers), 서비스 `@WebMvcTest`는 `@Import(SecurityConfig)` + `jwt()`로 바꾸고 토큰 없으면 401, 결제 장애 주입 ADMIN 확인 추가
- 한계(A-2 당시): 가입한 사용자는 포인트 계정이 없었다(포인트 시드 1~4만). → A-3-2 에서 `UserRegistered`(auth.events)로 해결

**A-3-1 order·payment 조회 보강, 주문 Idempotency-Key (PR #33) 에서 한 것 (결정·확인 사항)**
- 내 주문 목록 `GET /orders?before=<orderId>&size=`(Gateway `/api/orders`), 내 결제 목록 `GET /payments?before=<paymentId>&size=`(Gateway `/api/payments`, 정확 경로를 라우트에 추가). 알림과 같은 커서 페이징(`size` 1~50, 기본 20, 최신순, 다음 쪽은 마지막 id). 경로에 사용자 id 없이 토큰 `sub`로만 거른다
- 헥사고날 그대로: `port.in` `ListMyOrdersUseCase`·`ListMyPaymentsUseCase`(조회 DTO `OrderSummaryResult`·`PaymentSummaryResult`) → 조회 전용 서비스(`OrderQueryService`·`PaymentQueryService`) → `port.out` `Load*SummariesPort` → JdbcClient 어댑터. 주문 줄은 주문 id 목록으로 한 번에 읽어 쿼리 2개(N+1 없음). 결제 목록은 PG 거래 id를 내보내지 않는다. 결제 응답에 `updatedAt` 필드 추가
- Flyway order V6 / payment V6: `(user_id, id)` 인덱스, 기존 `(user_id)` 인덱스는 앞부분이라 삭제
- 주문 `Idempotency-Key`(선택, 1~100자 보이는 ASCII): `order_idempotency_keys (user_id, idempotency_key)` PK + `order_id`(orders FK, `deferrable initially deferred`: 키를 먼저 선점하고 주문을 나중에 넣으므로). 주문 트랜잭션 안에서 `insert … on conflict do nothing`으로 선점 → `processed_message`와 같은 원리로 동시 요청도 하나만 만든다. 같은 본문(줄은 상품 id 순 정렬·수량·단가·포인트의 SHA-256)이면 처음 주문을 `200` + `Idempotent-Replayed: true`, 다르면 `422`(새 `UnprocessableRequestException`). 키 선점 + 주문 + Saga + 커맨드 outbox = 한 트랜잭션
- `PlaceOrderUseCase.placeOrder`가 `PlaceOrderResult(order, created)`를 돌려준다(컨트롤러가 201/200 구분)
- 시나리오 10 `scripts/smoke-idempotency.sh`(CI 두 모드, smoke-gateway 다음, 사용자 3): 같은 키 두 번, 동시 5번, 다른 본문 422, 두 주문 COMPLETED·포인트 2건분만 차감, 목록 커서·다른 사용자에게 안 보임
- 테스트: `OrderServiceTest`(키 6개), `OrderQueryAndIdempotencyIntegrationTest`(Postgres, 같은 키 8개 동시 → 주문·Saga·키 각 1행, 목록 커서), `PaymentSummaryPersistenceAdapterTest`, 컨트롤러 테스트, `GatewayRoutingTest`(목록 경로)
- 한계: 키는 7일 보존 뒤 정리 스케줄러가 지운다(4-4절 ②, 지난 키로 다시 보내면 새 주문). 처음 요청이 처리 중이면 같은 키 요청은 기다렸다가 결과를 받는다(409 즉시 반환 아님)

**A-3-2 가입 → 포인트 계정 (PR #34) 에서 한 것 (결정·확인 사항)**
- 메시지 계약(추가만): `UserRegistered(userId, registeredAt)`, 토픽 `Topics.AUTH_EVENTS = "auth.events"`(auth-service 소유). 키는 `userId`(주문과 상관없는 사용자 단위 사실이라 orderId 규칙의 예외, AGENTS.md 에 적음). 개인정보·비밀값은 싣지 않는다
- auth-service: `libs/outbox`·`messaging-contract`·Kafka 의존 추가, Flyway `V2__outbox.sql`(traceparent 포함, 다른 서비스와 같은 모양), `port.out` `UserEventPort` → `adapter.out.messaging` `UserEventOutboxAdapter`. `signUp` 에서 사용자 저장 직후 같은 트랜잭션으로 outbox. 구독하는 토픽은 없다. A-1 때 "Kafka·outbox 없음"이던 것을 바꿨다
- point-service: `AuthEventsListener`(이벤트 토픽: 관심 없는 타입 건너뜀, type 헤더 없음·본문·id·userId 이상은 DLT) → `OpenPointAccountUseCase` → `PointAccountService`(새 서비스 클래스, `PointService` 생성자는 그대로): `processed_message` 선점 → `PointAccount.open(userId, 가입 축하)` → `PointAccountPort.insertIfAbsent`(`on conflict (user_id) do nothing`). 이미 있는 계정(시드 등)은 그대로, 쓴 잔액을 되돌리지 않는다. 가입 축하 포인트 `point.account.signup-bonus`(`POINT_SIGNUP_BONUS`, 기본 1,000)
- 인프라: kafka-init 에 `auth.events`·`auth.events.DLT`·`__debezium-heartbeat.auth-outbox`, `infra/connect/auth-outbox.json`(slot `auth_outbox_slot`), Connect 에 `AUTH_DB_PASSWORD`, `auth_svc` replication 권한, `register-connectors.sh` 기본 목록에 추가, e2e Debezium 확인에 `auth_db` outbox 0행. 기존 로컬 볼륨은 `docker compose up` 때 postgres-init 이 권한을 다시 적용한다
- 시나리오 13 `scripts/smoke-signup-points.sh`(CI 두 모드, 시나리오 10 다음): 가입 → 몇 초 안에 1,000P 계정 → 300P 써서 주문 COMPLETED → 700P, 계정 행 1개·시드 그대로
- 테스트: `AuthServiceTest`·`AuthIntegrationTest`(outbox 행, 중복 가입은 행 없음. relay 는 `fixed-delay=1h` 로 돌지 않게), `PointAccountServiceTest`, `AuthEventsListenerTest`, `PointIntegrationTest`(Kafka 재전달·중복·늦은 이벤트)
- 시나리오 10 문서에 PR #33 CI 결과
- 한계: 가입 축하 지급은 `point_usages` 에 남지 않는다(F-2 포인트 내역 때 지급 기록을 따로). 가입 직후 계정이 생기기 전에 포인트를 쓰는 주문은 지금처럼 포인트 단계 실패 → 보상. 탈퇴·정지 이벤트 없음. 머지된 ADR 0008 의 "가입한 사용자에게 포인트 계정 없음" 한계는 고치지 않고 이 문서·시나리오 13 에 해결을 적는다

**F-1a Next.js 기본 구성·로그인 (PR #35) 에서 한 것 (결정·확인 사항)**
- F-1 을 둘로 나눴다(추천안): F-1a 기본 구성·인증(이번), F-1b 주문 화면(상품·주문 생성·목록·상세 Saga 타임라인). 인증이 모든 화면의 바탕이고 한 PR 에 다 넣으면 리뷰가 너무 커서
- 템플릿 `klmin/hexagonal-spring-next-template` main `4ca64fe` 의 `frontend/` 를 파일만 복사(메모의 `61c6ebc` 이후 `frontend/` 변경 없음). items 예시, `api:types`·`openapi-typescript` 제거. 응답은 zod 로 검증
- 설계는 ADR 0011: 브라우저는 Next 만, Next 서버만 Gateway(`BACKEND_URL` 기본 :8000). 토큰은 Next 가 httpOnly·Secure·SameSite=Lax 쿠키 `cs_access`(토큰 수명 − 30초)·`cs_refresh` 로. 로그인·가입(바로 로그인)·로그아웃은 Server Action
- `src/proxy.ts`(Next 16 의 Middleware): access 없고 refresh 있으면 auth-service refresh → 응답·이번 요청 모두 새 쿠키. 같은 refresh token 은 프로세스 안에서 한 번으로 묶고 결과를 10초 남김(옛 쿠키로 온 요청이 재사용 탐지에 걸리지 않게). 거절이면 쿠키 지우고 `/login?next=`. `next` 는 사이트 안 경로만
- 홈 = 내 포인트(가입 직후 계정이 없으면 "만드는 중" 안내). 헤더에 사용자 번호(토큰 `sub` 표시용)·로그아웃
- 개발 서버는 3001(그때 3000 은 Grafana. F-2b 뒤 Grafana 는 3030, 화면은 3500). `.claude/launch.json` 은 로컬용이라 커밋하지 않았다
- 확인(로컬, 인프라 + auth·point·gateway jar + `next dev`): 브라우저로 로그인 실패·성공·로그아웃, `document.cookie` 빈 문자열, 가입 → "만드는 중" → 1,000P. curl 로 proxy refresh → 새 쿠키 2개, 10초 안 옛 토큰 → 같은 결과, 유예 지난 옛 토큰 → 쿠키 삭제 + `/login?next=%2Forders`(auth-service "재사용, 그 기기 세션 폐기"). Playwright `e2e/auth.spec.ts` 2개 통과
- Playwright 첫 실행 실패: 로그인 실패 응답 뒤 React 가 폼을 초기화하는 시점이 테스트의 다음 입력보다 늦어 비밀번호가 지워졌다. 테스트가 새 화면에서 다시 로그인하게 고침(사람이 입력하는 속도에서는 생기지 않음)
- CI `frontend`: format·lint·typecheck·Vitest(33개)·`next build`·Docker 빌드. 로컬 Node 24.13 은 engines(`^24.15`) 경고만 나고 동작한다. CI 는 Node 26
- Codex 리뷰 반영: (P1) BFF 를 거치면 Gateway `/auth/**` IP rate limit 이 Next 주소 하나로 묶여 사용자끼리 버킷을 나눠 썼다 → Next 가 브라우저 IP 를 `X-Forwarded-For` 로 넘기고 Gateway 는 `gateway.trusted-proxies`(`GATEWAY_TRUSTED_PROXIES`, 기본 루프백)에서 온 연결일 때만 그 맨 오른쪽 값을 쓴다(`ClientIpResolver`, ADR 0008·0011). 배포에서는 Next 대역으로 두고 Next 앞에 프록시를 둔다. (P2) `/	/evil.example` 처럼 URL 파서가 지우는 문자로 open redirect → 제어문자·공백·역슬래시 거부 + 파싱한 origin 확인
- CI 재실행 1번: saga(scheduler) 인프라 기동에서 Maven Central 이 Debezium 플러그인 다운로드에 429 를 돌려줌(코드와 무관, 실패한 잡만 재실행해 통과)
- 한계: refresh 묶기는 Next 인스턴스 안에서만(인스턴스 사이는 백엔드 유예 20초). 브라우저 e2e 를 CI 에 넣을지는 F-2 끝에

**F-1b 주문 화면 (PR #36) 에서 한 것 (결정·확인 사항)**
- 화면: 홈 = 내 포인트 + 상품 1~5(이름·가격은 `src/lib/products.ts` 고정, 재고는 `GET /api/stocks/{id}`), `/orders/new` 주문(수량·포인트·결제할 금액), `/orders` 내 주문(커서 `?before=`, 20개씩), `/orders/[orderId]` 주문 상세(주문 내용 + Saga 단계 + 기록). 헤더에 "내 주문"
- 상품 가격: 준비 메모 #5 (a) 그대로. 고정 목록의 가격을 `unitPrice` 로 보낸다(폼 값이 아니라 서버 액션이 목록에서 읽는다). 서버가 가격을 정하지 않는 것은 한계(후속 4 product-service)
- 주문 `Idempotency-Key`: 폼을 열 때 서버가 UUID 를 정해 hidden 으로 둔다. 응답을 못 받은 실패(시간 초과)·검증 오류는 같은 키를 다시 쓰고, 같은 키에 다른 내용(422)일 때만 새 키. 버튼을 여러 번 눌러도 주문 한 건(Playwright 로 같은 폼 세 번 제출 → 목록에 1건)
- 폼 제출: 하이드레이션 뒤에는 `onSubmit` 에서 Server Action 을 직접 불러 React 의 제출 후 폼 초기화를 피한다(입력이 실패 뒤에도 남음). 하이드레이션 전 제출도 `action` 으로 Server Action 에 간다(처음에는 빠져 있어 GET 으로 키가 URL 에 실렸다. Playwright 로 잡아 고침)
- Saga 단계: `src/lib/orders/saga-view.ts` 순수 함수가 기록(history)의 응답 이벤트로 재고·포인트·결제·완료 각 단계를 완료·진행 중·실패·되돌림(무엇으로)·건너뜀으로 나눈다. 포인트 0 이면 포인트 단계, 결제 금액 0 이면 결제 단계를 건너뛴다(OrderSaga 와 같다). 취소 뒤 오지 않은 단계는 "진행 안 함". 기록은 정방향·재시도·실패·보상 색으로 구분하고 이벤트 이름·시각(ms)·사유를 그대로 보여 준다
- 진행 중이면 상세 화면이 1초마다 `router.refresh()`(최대 2분, 그 뒤 "다시 확인" 버튼). 끝나면 멈춘다
- 남의 주문·없는 주문은 백엔드가 같은 404 → `notFound()`. 로그인이 풀려 `authedRequest` 가 던지는 redirect 는 `unstable_rethrow` 로 삼키지 않는다(주문 액션, 재고 병렬 조회)
- 확인(로컬, 인프라 + 서비스 jar 6개 + `next dev`): 브라우저로 정상 주문(재고 → 포인트 → 결제 → 완료), 품절(재고 예약 실패 → 되돌릴 것 없이 취소), 포인트 부족(포인트 실패 → 재고 해제 → 취소), 결제 거절 주입(결제 실패 → 포인트 환불 → 재고 해제 → 취소), 결제 4초 지연 주입("결제 중"에서 새로고침 없이 "완료"로)
- Playwright `e2e/orders.spec.ts` 5개(정상·품절·포인트 부족 보상·중복 제출 1건·남의 주문). 시나리오마다 새로 가입해 시드 잔액에 기대지 않는다. 병렬로 돌리면 가입·로그인이 한 IP 로 몰려 Gateway `/auth` rate limit(초당 5)에 걸려 `workers: 1` 로 바꿨다. 가입 직후 포인트 확인이 가입 화면 안내 문구("1,000P 를 드립니다")에 잘못 맞던 것도 고침
- Vitest 55개(+ Saga 단계 8, 주문 입력 4, 주문 액션 6)
- Codex 반영(P2): 주문과 Saga 를 따로 읽는 사이 Saga 가 끝나면 주문이 PENDING 으로 남아 갱신이 멈췄다 → 둘 다 끝났을 때만 멈춘다
- 한계: 가격은 클라이언트(Next) 고정 목록. 진행 표시는 폴링(1초). 주문 취소 API 는 없다(Saga 가 끝나야 결과가 난다)

**F-2a 포인트·결제 내역·알림 (PR #38) 에서 한 것 (결정·확인 사항)**
- 포인트 내역 API `GET /points/me/history?before=&size=`(Gateway `/api/points/me/history`, 기존 라우트 그대로). 다른 목록과 같은 커서 모양(`size` 1~50, 기본 20, 최신순). 항목: `entryId`(커서), `kind`(`ORDER` 또는 `SIGNUP_BONUS`), `orderId`(주문 사용만), `amount`, `status`(`USED`·`REJECTED`·`REFUNDED` 또는 `GRANTED`), `reason`, 시각
- 가입 축하 지급을 어떻게 보일지(시작 메모의 숙제): **지급 기록 테이블 `point_grants`(V5)를 두고 계정을 만든 트랜잭션에서 함께 INSERT**(처리 기록 + 계정 + 지급 기록 = 한 트랜잭션, 계정이 이미 있거나 0P 면 남기지 않음). 대안이던 "잔액 응답에 가입 축하 금액만 싣기"는 지급 종류가 늘면 다시 바꿔야 해서 버림
- 두 기록을 한 목록으로: 주문 id(order-service)와 지급 id(point-service) 모두 UUIDv7 이라 id 하나로 정렬·커서. 각 표에서 최신 size 개씩 읽어 `union all` 후 다시 size 개(인덱스 `(user_id, order_id)`·`(user_id, id)`). 두 서비스 시계가 조금 달라도 커서가 같은 id 라 쪽 사이에 빠지거나 겹치는 항목은 없다(순서만 수 ms 어긋날 수 있음)
- 사용자를 모르는 기록(사용 전에 온 환불, `user_id` null)은 누구의 내역에도 안 나온다. 거절(`REJECTED`)은 "사용 안 됨", 보상 환불(`REFUNDED`)은 "환불됨"으로 잔액 변화 0 으로 보여 준다(한 주문 = 한 줄)
- 화면: `/points`(잔액 + 내역, 주문 사용은 주문 상세 링크), `/payments`(결제 내역, 상태 5가지 문구), `/notifications`(알림, 숫자 커서). 헤더에 포인트·결제·알림. 문구·커서 검사는 `src/lib/history/` 순수 함수(Vitest 63개, +8). 잘못된 `?before=` 는 첫 쪽으로
- 확인(로컬, Debezium 모드 서비스 7개 + 커넥터 5개 + `next dev`): point-service 테스트 51개(Testcontainers 포함), 시나리오 13(13d 추가) PASS, user1 로 세 화면·다음 쪽 링크, Playwright 9개(새 `e2e/history.spec.ts` 2개: 가입 축하 → 주문 사용 → 결제 완료 → 완료 알림, 포인트 부족 → "사용 안 됨"·결제 없음·취소 알림)
- 이 PC 환경 메모: Node 22.12 에서는 Vitest 가 undici 로드에 실패한다(engines `^24.15`). `npx -p node@24 node node_modules/vitest/vitest.mjs run` 처럼 Node 24 로 돌렸다. Playwright 브라우저(1255)가 없어 설치된 Edge 를 `launchOptions.executablePath` 로 지정한 임시 설정으로 돌렸다(커밋 안 함)
- 한계: F-2a 전에 가입해 계정이 이미 있던 사용자는 지급 기록이 없다(로컬·CI 데이터만). 시드 사용자 1~4 의 시작 잔액도 지급 기록이 아니다(시드)

**F-2b 로그인 기기·관리자·CI 브라우저 e2e (PR #39) 에서 한 것 (결정·확인 사항)**
- `/sessions`: 헤더의 "사용자 #N" 을 누르면 간다. auth-service `GET /auth/sessions` 에 Bearer + refresh 쿠키(이 기기 표시)를 Next 서버가 보낸다. 이 기기는 맨 위·"이 기기" 표시만(로그아웃은 헤더 버튼), 다른 기기는 "로그아웃"(`DELETE /auth/sessions/{id}`, 소유자 검사는 auth-service), "모든 기기에서 로그아웃"(`POST /auth/logout-all`) 뒤 이 브라우저 쿠키도 지우고 로그인 화면. Server Action 은 세션 id 를 UUID 형식으로 먼저 거르고, 이미 없는 세션(404)은 목록만 다시 그린다. 기기 이름은 User-Agent 에서 브라우저·OS 만(`lib/auth/device.ts`)
- 로그아웃한 다른 기기는 access token(최대 15분)이 끝나면 proxy 의 refresh 가 거절돼 로그인 화면으로 간다(즉시 차단 없음, ADR 0008 한계 그대로). Playwright 는 그 기기의 access 쿠키만 지워 확인한다
- `/admin`: 토큰 `roles` 에 ADMIN 이 없으면 404(메뉴도 안 보임). 표시용일 뿐 권한은 Gateway `/api/admin/**` = ADMIN 과 payment-service 가 서명된 토큰으로 검사한다(위조 쿠키로 화면을 열어도 API 403 → 404). 결제 장애 주입 폼(승인·거절·지연 ms, 0~60,000), DLT 는 준비 메모 #6 대로 화면 없이 Kafka UI(`:8989`)·`scripts/dlt.sh` 안내
- 폼은 제어 컴포넌트 + `onSubmit` 에서 Server Action 을 직접 부른다. 처음에는 저장 뒤 React 의 폼 초기화로 라디오가 옛 값으로 돌아가 보였다(Playwright 로 잡음). F-1b 주문 폼과 같은 방식
- **브라우저 e2e 를 CI 에 넣었다**(준비 메모 "F-1 CI" 판단): 새 워크플로 `browser-e2e`(frontend·서비스·infra 변경 때). bootJar + `next build` + Playwright chromium → 인프라 + 서비스 7개(스케줄러 relay) + `next start :3500` → `e2e/` 13개. e2e(saga) 워크플로에 붙이지 않은 이유: 시나리오 9 때문에 Gateway 사용자 rate limit 을 초당 5 로 낮춰 띄우는데, 화면은 요청 한 번에 API 를 여러 개 불러 429 가 섞인다. 실패하면 Playwright 결과를 artifact 로 올린다
- 확인(로컬, 서비스 7개 Debezium 모드 + `next dev`): Vitest 83개(+20: 토큰 roles, 기기 관리 호출, 기기 이름, 장애 입력, 두 Server Action), lint·typecheck·format, Playwright 13개(새 `sessions.spec` 2개: 다른 기기 로그아웃 → 그 기기 refresh 거절, 모든 기기 로그아웃 / `admin.spec` 2개: 거절 주입 → 결제 실패 → 포인트 환불·재고 해제·내역 "환불됨"·결제 "거절" → 정상 승인으로 되돌림, 일반 사용자는 메뉴 없음·404)
- 후속 2 완료: README 상태·구성 갱신. 태그 `v0.4-auth-frontend`

### F-2 시작 메모 (2026-11-24 정리, 여기서 바로 시작)

F-2 = 후속 2 마지막. 남은 화면: 포인트(잔액·내역), 결제 내역, 알림, 로그인 기기 관리, 관리자(결제 장애 주입). 범위·결정은 아래 "프론트엔드 준비 메모"를 따른다(#6 DLT 는 화면 없이 Kafka UI 링크·`scripts/dlt.sh` 안내, #7 포인트 내역 API 추가).

**화면별 백엔드 API (Gateway 기준)**

| 화면 | API | 있나 |
|---|---|---|
| 포인트 잔액 | `GET /api/points/me` | 있음 (홈에서 씀) |
| 포인트 내역 | point-service 에 내 `point_usages` 조회(커서 페이징, 다른 목록과 같은 모양) | F-2a 에서 추가: `GET /api/points/me/history` (지급 기록은 `point_grants`) |
| 결제 내역 | `GET /api/payments?before=&size=` | 있음 (A-3-1) |
| 알림 | `GET /api/notifications/me` (커서) | 있음 |
| 로그인 기기 관리 | `GET /auth/sessions`, `DELETE /auth/sessions/{id}`, `POST /auth/logout-all` (Bearer access token) | 있음 (A-1). Next 에서 부를 때는 `lib/auth/backend.ts` 처럼 `ClientInfo`(브라우저 IP)를 넘긴다 |
| 관리자 결제 장애 주입 | `GET/PUT /api/admin/payment-faults` (`mode`: APPROVE·DECLINE·DELAY, `delayMillis`), ADMIN 역할 | 있음. 메뉴는 토큰 `roles` 에 ADMIN 이 있을 때만 보이고, 권한 검사는 백엔드 |

**PR 나누기 (추천안, 그대로 진행)**
- F-2a (완료, 위 절): 포인트 내역 API(point-service, 백엔드 규칙대로 테스트·ArchUnit) + 포인트·결제 내역·알림 화면
- F-2b (완료, 위 절): 로그인 기기 관리 + 관리자 결제 장애 주입 화면 + 브라우저 e2e 를 CI 에 넣을지 판단(준비 메모 "F-1 CI" 항목) + 후속 2 마무리(README. 태그를 붙일지는 사용자에게 묻는다)

**로컬 실행 (F-1b 때 쓴 방법)**
- 인프라: `docker compose -f infra/docker-compose.yml up -d --wait`
- 서비스: `./gradlew build` 후 `java -jar services/<이름>/build/libs/<이름>-0.0.1-SNAPSHOT.jar` (JDK 25. 이 PC는 `C:/Users/user/.jdks/openjdk-25.0.2`). 화면 전체에 필요한 것: auth 8086, point 8083, order 8081, inventory 8082, payment 8084, notification 8085, gateway 8000
- 화면: 사용자 SPA 는 `cd frontend && pnpm install && pnpm dev:web` (5173, gateway 8000 으로 프록시, frontend/README.md). Next 는 `cd frontend/next && npm run dev` (3500, Grafana 는 3030). Playwright: `pnpm --filter web test:e2e`·Next 는 `npm run test:e2e` (한 worker). Node 는 24.15 이상(22 에서는 Vitest 가 undici 로드 실패)
- 관리자 토큰: `admin` / `local-dev-pass` 로 `POST localhost:8000/auth/login`. 결제 장애 주입은 확인 뒤 `{"mode":"APPROVE","delayMillis":0}` 로 되돌린다
- Redis·Kafka 컨테이너를 다시 띄우면 오래 떠 있던 gateway 가 `/auth` 요청에 응답하지 않은 적이 있다(F-1a). 그러면 gateway 를 다시 띄운다

**DDD 점검 결과와 후속 후보 (2026-11-24 사용자 질문. 2026-11-25 후보 1·2 완료, 정리는 ADR 0015)**
- 이미 된 것: 서비스 = bounded context(DB 분리, 메시지로만 연결, 계약은 `messaging-contract`). 행위를 가진 애그리거트(`Order`·`OrderSaga`·`Stock`·`StockReservation`·`PointAccount`·`Payment`·`User`·`RefreshFamily`, setter 없음). 도메인 모델과 JPA 엔티티 분리(ADR 0002: 애그리거트는 순수 자바, `@Entity` 는 어댑터 안 package-private, ArchUnit 이 검사). 루트마다 리포지토리(포트), 다른 애그리거트는 ID 참조, 쓰기만 애그리거트·조회는 DTO
- 의도적 타협(바꾸지 않음): 재고 예약은 한 트랜잭션에서 여러 `Stock` + `StockReservation` 을 바꾼다(ADR 0002). 도메인 이벤트 객체 없이 애플리케이션 서비스가 outbox 포트에 쓴다. notification 은 단순 구조
- 후보 1 (완료, PR #56~#59): 값 객체. 원칙: 규칙이 있는 값만 감싼다, 도메인 안에서만 쓰고 DB 컬럼·메시지 계약·port.in Command·조회 DTO 는 원시 타입(스키마·계약 변경 없음), 서비스끼리 공유하지 않고 서비스마다 자기 타입(서비스 경계 규칙). 도메인 이벤트 객체는 도입하지 않는다(이벤트 종류가 적고 발행 지점이 한 곳, `SagaAction`·`boolean` 반환으로 도메인이 이미 결정) — 후보 2 ADR 에 이유를 적는다. 원래 메모: 금액·포인트·수량·userId 가 `long`/`int` 라 "0 이상"·"포인트와 원화 구분" 규칙이 흩어져 있다 → `Money`·`Points`·`Quantity` 등. 추천 시점은 F-2 다음 별도 PR
- 후보 2 (완료, ADR 0015): 컨텍스트 맵 + 용어집 ADR(서비스 관계: 오케스트레이터·참여자·순수 소비자·공개 이벤트. 용어: 예약·확정·해제, 차감·환불, 보상). F-2b 끝에 붙여도 된다

### 프론트엔드 준비 메모 (2026-11-23 정리, A-3·F-1 시작 전에 읽기)

**백엔드는 프론트에 아직 부족하다 (A-3).** A-2까지로 인증·Gateway·소유권은 끝났지만, 화면이 쓸 API 중 없는 것이 있다. 지금 있는 API(Gateway 기준): `POST /auth/signup|login|refresh|logout|logout-all`, `GET/DELETE /auth/sessions`, `POST /api/orders`, `GET /api/orders/{id}`, `GET /api/orders/{id}/saga`, `GET /api/stocks/{productId}`, `GET /api/points/me`(잔액만), `GET /api/payments/orders/{orderId}`, `GET /api/notifications/me`(커서 페이징), `GET/PUT /api/admin/payment-faults`

| # | 없는 것 | 왜 필요 | 제안 | 결정 |
|---|---|---|---|---|
| 1 | 내 주문 목록 (`GET /orders?before=&size=`) | 주문 목록 화면 | order-service, 알림처럼 커서 페이징, DTO 직접 조회 | A-3-1 |
| 2 | 가입한 사용자의 포인트 계정 | 지금은 시드 1~4만 계정이 있어, 새로 가입하면 포인트를 쓰는 주문이 실패한다 | auth-service 에 outbox 를 붙여 `UserRegistered`(`auth.events`, 키 = userId) → point-service 가 멱등하게 계정 생성(가입 축하 포인트). 분산 정합성 주제와도 맞음 | A-3-2 |
| 3 | 주문 `Idempotency-Key` (브리프 시나리오 10) | 결제 버튼 두 번·새로고침에도 주문 1건 | order-service 에 `(user_id, idempotency_key)` 유니크 + 같은 키면 처음 주문 반환. 시나리오 10 문서·스크립트 | A-3-1 |
| 4 | 내 결제 목록 (`GET /payments`) | 결제 내역 화면 | payment-service, 커서 페이징 | A-3-1 |
| 5 | 상품 카탈로그(이름·가격) | 상품 목록·주문 화면. 지금은 재고(수량)만 있고 **가격을 클라이언트가 보낸다**(`unitPrice`) | (a) 프론트에 상품 1~5 를 고정 목록으로 두고 가격 문제는 한계로 기록 (b) product 정보를 inventory 에 넣고 주문 시 가격을 서버가 정함(주문 Saga 변경 큼) (c) 후속 4(검색, product-service) 때 | **(a) 로 결정**: 프론트에 상품 1~5 고정 목록(이름·가격), 가격을 클라이언트가 보내는 문제는 README·PROGRESS 한계에 적는다 |
| 6 | 관리자 DLT 조회·재처리 API | 관리자 화면 | 지금은 CLI(`tools/dlt-replay`)뿐. HTTP 로 내려면 어느 서비스가 맡을지(새 admin 서비스 vs 도구를 서버로) 정해야 함 | **결정**: F-2 관리자 화면은 결제 장애 주입만, DLT 는 Kafka UI 링크와 `scripts/dlt.sh` 안내 |
| 7 | 포인트 사용 내역 | 포인트 화면 | point-service `point_usages` 를 내 것만 조회 | F-2 (point-service 에 조회 API 추가) |

A-3 은 두 PR: A-3-1(1·3·4, order·payment 조회와 멱등 주문) → A-3-2(2, 서비스 간 이벤트라 따로).

**그 밖에 정해 둔 것 (추천안)**
- `Idempotency-Key`: 헤더 필수 아님(없으면 지금처럼), 있으면 `(user_id, idempotency_key)` 유니크. 같은 키 + 같은 본문이면 처음 주문을 `200` 으로, 같은 키 + 다른 본문이면 `422`. 키 보존 기간 정리 작업은 한계로
- 목록 API 는 알림과 같은 커서 페이징(`before` = 마지막 id, `size` 1~50, 최신순). UUIDv7 id 라 시간순 정렬과 같다
- 가입 축하 포인트: 1,000P. `UserRegistered` 가 늦거나 중복돼도 계정은 하나(`user_id` 유니크, `processed_message`). 포인트 계정이 아직 없을 때 주문하면 지금처럼 포인트 단계 실패 → 보상
- F-1 CI: `frontend` 워크플로(lint, typecheck, Vitest, `next build`)만 PR 마다. Playwright 는 로컬 시나리오로 두고, 전체 스택 + Next 를 띄우는 CI e2e 는 F-2 끝에 판단
- F-1 화면 범위: 로그인·회원가입·로그아웃, 상품 목록(고정), 주문 생성, 내 주문 목록, 주문 상세(Saga 단계 타임라인·보상 경로). F-2: 포인트(잔액·내역), 결제 내역, 알림, 로그인 기기 관리, 관리자(결제 장애 주입)

**F-1 템플릿: 가져온다 (사용자 결정).** 사용자 공개 저장소 `klmin/hexagonal-spring-next-template` 의 `frontend/`(확인 시점 main `61c6ebc`, 2026-11-23)를 이 저장소 `frontend/` 로 **파일만 복사**한다(git 이력 X, 가져온 커밋은 ADR 0011 에 적음).
- 들어 있는 것: Next 16.4 App Router·서버 액션, React 19.3, `server-only` API 클라이언트(`src/lib/api/client.ts`, Problem Details → `ApiError`, 10초 타임아웃, 요청 시점 env), zod env(`src/lib/env.ts`, `BACKEND_URL`), Tailwind 4 + **shadcn/ui 이미 설정됨**(`components.json`, button·card·input·label·textarea), Vitest + Testing Library, Playwright(`e2e/`), ESLint·Prettier, Dockerfile, Node 22/24+
- 지울 것: 예시 `items` CRUD(`src/app/items`, `src/lib/api/items*`)
- **API 타입은 zod 로 직접 쓴다** (사용자 결정). 템플릿의 `api:types`(openapi-typescript, `../openapi/openapi.json`)는 우리 서비스에 OpenAPI 문서가 없어 스크립트·`schema.d.ts` 를 빼고, 응답을 zod 스키마로 검증한다(API 가 열 개 남짓)
- 템플릿 `frontend/AGENTS.md` 의 경고: Next 16 은 학습 데이터와 다르니 `node_modules/next/dist/docs/` 를 먼저 읽을 것
- 구조: 템플릿 기본형(라우트 colocation), 화면이 늘면 `features/<기능>/{api,components}` (설계 메모)
- `BACKEND_URL` = Gateway `http://localhost:8000`. Next 서버만 Gateway 를 부른다(브라우저는 Next 만). CORS 불필요

**F-1 인증 흐름 (ADR 0008 과 맞출 것)**
- 로그인: 서버 액션이 `POST /auth/login` → 받은 access token 과 응답 `Set-Cookie` 의 refresh token 을 **Next 가 브라우저에 httpOnly·Secure·SameSite=Lax 쿠키로** 심는다(localStorage 금지)
- API 호출: 서버에서 access 쿠키를 `Authorization: Bearer` 로 붙인다
- refresh: middleware(또는 서버 헬퍼)가 access 만료면 `POST /auth/refresh` 에 refresh 쿠키를 `Cookie: refresh_token=…` 로 넣고 **`X-Requested-With` 헤더를 반드시 붙인다**(없으면 403). 응답에 `Set-Cookie` 가 없으면(동시 refresh 유예) refresh 쿠키는 그대로 두고 access 만 바꾼다. 같은 사용자의 동시 refresh 는 single-flight 로 묶는다
- 401 이면 `/login`, 로그아웃은 `POST /auth/logout`(+ `X-Requested-With`) 후 두 쿠키 삭제
- 개발 사용자 `user1`~`user4` / `admin`, 비밀번호 `local-dev-pass` (README)
- F-1 e2e(Playwright)를 CI 에 넣을지(백엔드 전체 + Next 를 띄워야 함)는 F-1 에서 정한다

### 후속 2 설계 메모 (2026-11-23 사용자와 정리. 인증 부분은 ADR 0008 로 남김)

**인증: 자체 JWT auth-service (Spring Authorization Server는 쓰지 않음)**
- 로그인은 자체 회원(아이디·비밀번호) 하나, 클라이언트는 우리 Next 앱뿐이다. OAuth2/OIDC(SAS, Keycloak)는 외부 앱에 로그인 제공·소셜 로그인·여러 앱 SSO가 필요할 때 의미가 있어 지금은 과하다. password grant가 폐기돼 SAS로는 Next 화면에서 바로 로그인할 수 없다는 점도 이유. 필요해지면 서비스 쪽(resource server)은 그대로 두고 auth-service만 바꾼다
- auth-service (API만, 화면 없음, `auth_db` + Redis): `POST /auth/signup`, `/auth/login`, `/auth/refresh`, `/auth/logout`(+ 전체 로그아웃), `GET /.well-known/jwks.json`. 비밀번호 bcrypt/argon2, 로그인 시도 제한
- access token: JWT RS256, 10~15분, `kid` 포함, 클레임 `sub`(userId) · `roles`. 개인키는 auth-service만. 키 교체 때 JWKS에 새 키·이전 키를 함께 노출
- 권한: **roles만** 쓴다(`users` ↔ `user_roles`, 예: `USER`, `ADMIN`). Gateway는 경로별 역할(`/api/admin/**` = ADMIN), 서비스는 `@PreAuthorize` + 소유권 검사. **OAuth scope는 쓰지 않는다**(외부 앱에 권한을 위임할 때 필요한 개념이라 우리 앱 하나에는 의미가 없음). roles는 refresh 때 DB에서 다시 읽어 넣어, 역할 변경이 AT 수명(최대 15분) 안에 반영되게 한다
- 사용자 id는 bigint 유지(서비스 테이블·메시지 `userId: long`과 맞춤). 외부 노출이 필요해지면 `public_id uuid` 컬럼 추가
- refresh token: **opaque `familyId.secret`**(JWT 아님, secret은 랜덤 32바이트), 14일, httpOnly 쿠키(`Path=/auth`)로만. 서버에는 원본을 두지 않는다(split token)
- Redis 키 두 종류: `family:<familyId>` = { userId, agent, `current` = hash(secret), createdAt, 절대만료 } (TTL 14일), `user:<userId>:families` = familyId 목록(Sorted Set, 점수 = 만료 시각)
  - **로그인**(최초·재로그인 모두): familyId·secret 새로 생성 → family 저장 → families에 추가. 다른 family는 건드리지 않는다(여러 기기 동시 로그인)
  - **refresh**: RT에서 familyId를 꺼내 family 조회 → 없으면 401 / hash(secret) == current면 새 secret으로 current 교체·TTL과 점수 연장, 새 RT = 같은 familyId.새 secret / **다르면 이미 회전된 옛 RT 재사용 = 탈취 의심 → family 삭제** / 절대만료(예: 30일) 지나면 삭제 후 재로그인
  - **로그아웃**: family 삭제 + families에서 제거. **전체 로그아웃·비밀번호 변경·계정 정지**: 사용자 family 전부 삭제
  - 만료된 familyId는 로그인·기기 목록 조회 때 `ZREMRANGEBYSCORE`로 정리. 로그인 저장(family + families)은 한 트랜잭션(MULTI 또는 Lua)
  - 비교는 상수 시간(`MessageDigest.isEqual`)
- 여러 탭 동시 refresh 오탐: Next 서버 single-flight + 짧은 유예(직전 해시를 10~30초만 `previous`로 남겨 같은 새 토큰을 다시 돌려줌)
- 이미 나간 access token은 짧은 수명으로 감수(즉시 차단이 필요하면 사용자 토큰 버전을 Gateway에서 확인하는 방식 검토)
- 검증: Gateway 1차(JWKS 캐시, 실패면 401) + 각 서비스 resource server 재검증(내부망 무조건 신뢰 안 함). 소유권 검사는 지금처럼 서비스 안에서, `X-User-Id` 대신 JWT `sub`와 비교. 일반 API 요청마다 auth-service를 부르지 않는다
- 토큰 보관: Next 서버가 httpOnly·Secure·SameSite=Lax 쿠키로만. 브라우저 JS(localStorage)에 두지 않는다

**Gateway·배포 경계**
- Spring Cloud Gateway: `/auth/**` → auth-service(검증 없이 전달), `/api/**` → JWT 검증 후 서비스별 라우팅, 사용자별 rate limit(Redis), 역할 검사(`/api/admin/**`). Spring Cloud 2026.0 (Gateway 5.1, Boot 4.2 기준). 그래서 후속 2 시작 전에 Boot 4.1.2 → 4.2.0 으로 올렸다
- 외부 공개는 edge(k8s 단계의 Ingress)만. Gateway·서비스·DB·Kafka·Redis는 내부망

**프론트엔드: Next.js + Tailwind + shadcn/ui** (브리프, ADR 0011 예정)
- 템플릿 `hexagonal-spring-next-template/frontend`(Next 16 App Router, 서버 액션, `server-only` API 클라이언트, openapi-typescript, zod env, Vitest·Playwright)를 가져와 shadcn을 더한다
- 구조: 템플릿 기본형(라우트 colocation) + 화면이 늘면 `features/<기능>/{api,components}`. FSD는 이 규모에 과해서 쓰지 않는다
- 로그인 화면은 Next. middleware가 쿠키를 보고 access 유효 → 통과, 만료 → refresh, 둘 다 없음 → `/login`
- 화면(포트폴리오용으로 상황에 맞게 전부): 회원가입·로그인·로그인 기기 관리, 주문 생성·목록·상세(Saga 단계 타임라인, 보상 경로 표시), 포인트, 결제 내역, 알림, 관리자(결제 장애 주입, DLT 조회·재처리 등)

## 4-3. 후속 3. k8s (완료)

2026-11-24 사용자 합의: 아래 추천안대로 PR 셋, 세부 선택은 추천안대로. 결정은 [ADR 0014](adr/0014-k8s-deployment.md), 사용법은 [`deploy/README.md`](../deploy/README.md).

| 순서 | PR | 상태 |
|---|---|---|
| K-1 | 공용 서비스 이미지 + Helm 차트(Postgres·Redis StatefulSet, Strimzi Kafka·KafkaTopic, 서비스 7개, 화면) + CI kind 워크플로(시나리오 0·1·9·10) | 완료 PR #40 |
| K-2 | Strimzi `KafkaConnect`·`KafkaConnector` 로 Debezium relay(ADR 0004 의 배포 기준) + Debezium 발행 확인 | 완료 PR #41 |
| K-3 | ArgoCD(app-of-apps, CI kind 에서 GitHub 저장소를 sync 해 Healthy 확인) + edge(외부 공개는 이것 하나) + ADR 0014 보강 | PR #42 |

**K-1 (PR #40) 에서 한 것 (결정·확인 사항)**
- 이미지: `deploy/docker/service.Dockerfile` 하나로 7개. bootJar 를 받아 레이어로 풀어 비 root 로 실행. 이미지 안에서 Gradle 을 돌리지 않는다
- 차트 하나(`deploy/helm/commerce-saga`): 서비스는 `values.services` 의 한 항목(포트·DB·추가 env), 서비스마다 자기 DB 계정 Secret 만. Postgres·Redis 는 오퍼레이터 없이 StatefulSet·Deployment. Postgres 초기화 SQL 은 `infra/postgres/init` 사본(CI 가 diff)
- Kafka: Strimzi 1.3.1(2026-11-04) 이 지원하는 마지막 버전 **4.3.2**(KRaft 노드 하나). 클라이언트 4.4.0 과 호환. 토픽 16개(DLT 포함)는 `KafkaTopic`, 자동 생성 끔
- trace 없음(`TRACING_SAMPLING_PROBABILITY=0`, 클러스터에 Tempo 없음). auth-service replicas 1 + `Recreate`(임시 서명 키, 재배포 중 키가 다른 Pod 동시 응답 방지. Codex 지적)
- Codex 반영: (P2) 같은 태그 `dev` 로 다시 배포하면 Pod 가 안 바뀜 → `k8s-deploy.sh` 기본 태그를 빌드마다 새로. (P2) auth-service RollingUpdate 중 임시 키가 다른 Pod 둘 → `Recreate`
- CI `k8s`: kind(v0.33, 노드 1.37) → 이미지 빌드·`kind load` → Strimzi(Helm OCI) → 차트 → Ready 대기 → `port-forward` 로 compose 와 같은 포트 → 기존 스모크 그대로. 서드파티 액션은 커밋 해시로 고정(CodeQL 지적)
- 로컬에는 kind 가 없어(Docker Desktop 만) 렌더링·`helm lint`(alpine/helm 이미지)·order-service 이미지 실행까지 확인하고 배포는 CI 로 확인

**K-2 (PR #41) 에서 한 것 (결정·확인 사항)**
- Connect 이미지 `deploy/docker/connect.Dockerfile`: Strimzi Kafka 이미지(1.3.1, Kafka 4.3.2) + Debezium Postgres 플러그인(compose 와 같은 3.7.1.Final·SHA-512). Strimzi `build` 는 kind 에 레지스트리가 없어 쓰지 않음
- 차트 `debezium.enabled`(기본 true): `KafkaConnect` 하나(`strimzi.io/use-connector-resources`) + 서비스별 `KafkaConnector` 5개(compose `infra/connect/*.json` 과 같은 설정), heartbeat `KafkaTopic` 5개. outbox 가 있는 서비스는 `OUTBOX_RELAY_ENABLED=false`
- DB 비밀번호: 서비스 DB Secret → Connect 컨테이너 env → 커넥터 `${env:...}`(EnvVarConfigProvider). CR 에 비밀번호를 쓰지 않음
- CI `k8s`: 스모크 뒤 커넥터 5개 Ready, outbox 5개 비어 있음, 활성 replication slot 5개
- CI 첫 실행 실패: Strimzi v1 `KafkaConnect` 는 워커 그룹·내부 토픽을 config 가 아니라 spec 필드(`groupId`, `configStorageTopic` 등)로 받는다 → 고침
- Codex 반영 (P0): slot 이 생기기 전에 Debezium 모드로 쓰면 메시지를 잃는다(넣고 바로 지우므로). k8s 는 Pod 가 뜨자마자 Kafka 를 소비해 배포 순서로 막을 수 없다 → `OutboxWriter` 가 slot·publication 을 확인하고 없으면 `OutboxNotReadyException` 으로 롤백(리스너는 재시도, 유실 대신 지연). ADR 0014 K-2 추가 결정, `OutboxWriterIntegrationTest` 2개

**K-3 (PR #42) 에서 한 것 (결정·확인 사항)**
- ArgoCD app-of-apps: `deploy/argocd/root.yaml` 하나만 apply. 자식(Strimzi·Envoy Gateway = OCI Helm, commerce-saga = 이 저장소 차트)은 `deploy/argocd/apps` 작은 Helm 차트라 `revision` 값 하나로 같은 커밋을 본다. 플랫폼 sync-wave -2, CRD 가 없을 때는 `SkipDryRunOnMissingResource` + 재시도. OCI 저장소는 repository Secret(`enableOCI`)
- edge: Gateway API(`Gateway`·`HTTPRoute`) + Envoy Gateway(v1.10.0). ingress-nginx 은퇴(2026)로 Ingress 대신 표준의 다음 API. **화면(Next)만 공개**(ADR 0011 BFF), Spring Gateway·서비스·DB·Kafka·Redis 는 내부망. Envoy Service 타입은 값(kind = ClusterIP, LoadBalancer 면 주소가 없어 Programmed 안 됨)
- `scripts/k8s-argocd.sh`: 이미지 → kind(빌드마다 새 태그, root → 자식 Application 의 `image.tag` 로 전달. Codex P1: `dev` 고정이면 다시 돌려도 옛 이미지로 Synced·Healthy), ArgoCD(chart 10.18.0) 설치, root apply(PR 커밋으로 바꿔 넣음), 네 Application Synced·Healthy + 커넥터 Ready 대기
- CI `k8s` 의 `argocd` 잡: 위 스크립트 → edge 로 `/login` 200 → port-forward → 시나리오 0·1. 첫 실행에 통과
- 후속 3 완료. 태그 `v0.5-k8s`

## 4-4. 다음 작업 메모 (2026-11-25 사용자 결정)

정합성 점검(2026-11-25 사용자 질문)에서 정한 것. outbox 원자성, 멱등 두 겹, 행 락, 단계 타임아웃·역순 보상, 결제 조회 확정·늦은 승인 환불은 시나리오로 검증돼 있어 바꾸지 않는다. **실제 결함은 가격 하나**이고, 나머지는 운영·장애 대응 보강이다. 순서는 ①→④, 각각 PR 하나 이상.

| 순서 | 작업 | 내용 | 메모 |
|---|---|---|---|
| ① | 후속 4-1 가격 스냅샷 | 서버가 상품 가격을 정하고, 주문에 주문 시점 가격을 남긴다. 클라이언트가 보내는 `unitPrice`(5절 한계)를 믿지 않는다 | 시작 전 설계 메모 + 사용자 확인. 설계 확정(2026-11-25): 4-5절·ADR 0016. product-service 신설, 주문 때 동기 조회 + 화면 가격과 다르면 409, 장바구니 추가 |
| ② | 멱등 기록 정리 (완료, PR #74) | `processed_message`(메시지를 받는 서비스 전부)·`order_idempotency_keys` 의 보존 기간이 지난 행을 나눠서(예: 1,000건씩) 지우는 스케줄러. 기존 `SagaTimeoutScheduler`·`PaymentReconcileScheduler` 와 같은 모양 | 보존 기간: `processed_message` 는 Kafka 토픽 보존 + DLT 재처리 기간보다 길게(ADR 0006), `Idempotency-Key` 는 24시간~7일 중 PR 에서 정한다. 만료 뒤 같은 키는 새 주문이 되는 것을 문서에 남긴다. 비즈니스 기록(주문·Saga 기록·예약·사용·결제)은 지우지 않는다. 삭제는 여러 인스턴스에서 겹쳐도 결과가 같다 |
| ③ | 결제 서킷 브레이커 (완료, PR #76) | payment-service 의 PG 승인 호출에 서킷 브레이커. 타임아웃이 이어지면 회로를 열고, 열려 있는 동안은 **PG 를 부르지 않았으므로 확정 실패**(`PaymentFailed`)로 바로 응답 → Saga 가 곧바로 보상 | 반열림 상태의 시험 호출은 지금처럼 타임아웃이면 `UNKNOWN` + 보정(ADR 0007 그대로). 조회(`inquire`)·환불은 회로와 따로 둘지 PR 에서 정한다. 라이브러리(Resilience4j 등)는 PR 에서 고르고 이유를 적는다. 가짜 PG 장애 주입으로 시나리오 추가(PG 장애 중 주문 → 즉시 실패·보상 → 복구 후 정상) |
| ④ | 후속 4 나머지 (완료, PR #82~#94) | 상품 검색(테이블 CDC + Elasticsearch), 상품·가격 관리 이력 | 설계 확정(2026-11-25): 4-6절·ADR 0010 |

**정하고 미룬 것 (지금은 하지 않음)**
- 재고: 비관적 락(`SELECT … FOR UPDATE`, productId 순서)을 유지한다. 측정(시나리오 18, 2026-11-25): 인기 상품 하나는 약 150건/s 에서 막히고 인스턴스를 3개로 늘려도 그대로(락 대기 83~88%), 상품이 나뉘면 158 → 258건/s. 이 규모에는 충분해 바꾸지 않는다. 더 필요해지면 먼저 조건부 UPDATE 를 트랜잭션 끝으로 옮겨 락 쥐는 시간을 줄이고 같은 스크립트로 다시 잰다. 재고 버킷·Redis 선점은 하지 않음 → 후속 11(ADR 0023, 2026-12-01)에서 조건부 UPDATE 를 트랜잭션 끝으로 옮겼다. 재측정: 인기 상품 + 인스턴스 3개 약 153 → 217건/s(커밋은 여전히 락 안이라 상품이 나뉜 경우 약 255건/s 까지는 못 감), 인스턴스 하나·상품이 나뉜 경우는 그대로
- 주문 취소 API(내 주문·주문 상세 화면): Saga 진행 중 취소는 취소 요청을 기록하고 다음 응답에서 보상으로 돌린다. 완료된 주문 취소는 결제 환불 → 포인트 환불 → 재고 복구의 별도 취소 Saga. → 후속 8 에서 했다(ADR 0020: 별도 Saga 가 아니라 같은 Saga 의 취소 단계, PR #128~#131)
- PG 장애 대처 중 PG 이중화(다른 PG 로 우회)·결제 컨슈머 일시정지는 설명만 한다(가짜 PG 하나로는 보여 주기 어렵고, 결제는 빨리 실패시키는 쪽이 흔하다)
- 주문 진행 표시는 폴링(1초) 유지. SSE·웹소켓은 연결 관리 비용에 비해 이득이 작다

**AGENTS.md 서비스 간 동기 호출 규칙 (PR #63)**
- 금지 범위를 "서비스 간 모든 동기 HTTP"에서 "상태 변경"으로 좁히고, 조회는 이벤트로 받은 읽기 모델을 먼저 쓰며 동기 조회는 ADR 로 이유를 남긴 예외로, 외부 시스템 호출은 그 서비스 안에서 동기·트랜잭션 밖으로, 그중 상태나 돈을 바꾸는 호출(PG 결제·환불 등)은 타임아웃이면 "결과 모름"(ADR 0007)으로 적었다(알림 발송·외부 조회까지 조회 확정을 강제하지 않으려고 범위를 좁힘). ~~이 규칙 때문에 4-1 에서 order-service 는 가격을 동기 조회하지 않는다~~ → 다시 검토해(2026-11-25) 4-1 은 이 규칙의 "실시간 값이 꼭 필요할 때" 예외로 **동기 조회**한다. 이유는 ADR 0016(가격은 주문 순간 한 번, 실시간 값이 필요, 상태를 바꾸지 않음, Saga 와 무관). 실무에서 동기 호출이 흔하다는 것과 이 저장소가 장애 격리 때문에 상태 변경을 메시지로만 하는 것(ADR 0000)을 구분하려는 것. 지금 코드는 바뀌지 않는다. 머지된 ADR 0000 은 고치지 않는다

## 4-5. 후속 4-1 설계 메모 (2026-11-25 사용자 확인)

결정과 이유는 [ADR 0016](adr/0016-order-price-sync-query.md). 흔한 커머스 흐름(목록 가격은 안내용 → 주문 직전 서버가 다시 계산 → 다르면 알리고 재확인 → 주문에 스냅샷)을 따른다.

| PR | 범위 |
|---|---|
| 4-1a product-service (완료, PR #65) | 새 서비스(헥사고날, 자기 DB `product_db`). 상품 등록·수정·가격 변경(ADMIN), 가격 변경 이력 `product_price_history`(이전·새 가격, 바꾼 사람 = JWT `sub`, 시각. 가격 변경과 같은 트랜잭션), 판매 중지. 공개 조회: 목록(페이지)·상세·여러 건(`GET /products?ids=`). Flyway 시드 = 지금 프론트 고정 상품 1~5(재고 시드와 같은 id). Gateway `/api/products/**`, compose·Helm·CI 에 서비스 추가. 메시지는 주고받지 않는다(Kafka·outbox 없음) |
| 4-1b 서버 가격 (완료, PR #68) | order-service `ProductPricePort`(adapter.out, RestClient, 타임아웃 2초, 재시도 없음, 트랜잭션 밖). 화면 가격(`unitPrice`)과 다르면 409 + 줄별 현재 가격, 같으면 서버 가격 스냅샷. 없는·판매 중지 상품 422, product 장애 503. 이때는 `Idempotency-Key` 를 기록하지 않음. 프론트 상품 목록을 API 로, 409 확인 창. 시나리오 문서(가격 변경 뒤 주문) |
| 4-1c 장바구니 (완료, PR #72) | order-service `cart_items`(user_id, product_id 유니크, 수량, 담을 때 가격). 담기·수량 변경·빼기·조회(현재 가격과 비교해 바뀐 줄 표시, product 장애면 표시 없이 담을 때 가격)·장바구니 주문(주문 생성 + 주문한 줄 삭제 = 한 트랜잭션, 409 는 4-1b 와 같음). 내 장바구니만(JWT `sub`), 최대 50줄. 프론트 장바구니 화면 |

정해서 진행한 것: 타임아웃 2초, 가격이 오르든 내리든 409, 장바구니 50줄, 상품 조회는 로그인 없이 공개(order 는 Gateway 를 거치지 않고 클러스터 안에서 호출, 토큰 전달 없음), 메시지 계약은 바꾸지 않음, `product.events` 는 만들지 않음(소비자가 생기면 추가).
k8s: product-service 를 Helm 차트에 추가하고 기존 kind CI 로 같이 확인한다. Elasticsearch 는 ④에서 따로.

## 4-6. 후속 4 나머지 설계 메모: 상품 검색(테이블 CDC + Elasticsearch)·상품 관리 이력 (2026-11-25 사용자 확인: 추천안대로)

브리프 "상품 검색" 절의 구성(쓰기 Postgres, 검색 ES = CQRS)을 따르고, Debezium 을 outbox 릴레이가 아닌 **테이블 CDC(데이터 복제)** 로도 써서 두 쓰임새를 보여 준다. 결정은 ADR 0010(브리프에서 번호를 비워 둠)으로 남긴다.

```
product-service ─ products 테이블 ─ Debezium(테이블 CDC) ─▶ product.cdc.products ─▶ search-service ─▶ Elasticsearch
                                                                                         ▲
                                         화면 검색창 ─▶ Gateway /api/search/** ──────────┘
```

**정할 것과 추천**

| # | 정할 것 | 추천 | 이유·대안 |
|---|---|---|---|
| 1 | 검색 서비스 모양 | `search-service` 하나가 ES 를 소유: CDC 소비(색인) + 검색 API | 서비스가 자기 저장소를 가진다는 규칙과 맞다. 브리프의 `search-indexer`(색인만) + 검색 API 분리는 서비스가 하나 더 늘고 ES 를 둘이 같이 쓰게 된다 |
| 2 | CDC 를 쓸지, `product.events`(outbox)로 할지 | **테이블 CDC** (브리프 의도). 대신 테이블이 다른 서비스에 새는 것을 줄인다: 커넥터 `column.include.list` 로 검색에 필요한 열만, `ExtractNewRecordState` 로 변경 후 행만 보내고, 이 토픽 모양을 product-service 의 계약으로 문서화(열은 추가만) | 테이블 CDC 는 내부 스키마가 곧 계약이 되는 약점이 있다(ADR 에 적음). outbox 이벤트가 더 깔끔하지만 이미 3단계에서 보였고, "Debezium 의 두 쓰임새"가 이 단계의 목적 |
| 3 | 토픽·키 | `product.cdc.products`, 키 = 상품 id | AGENTS.md 키 규칙(orderId, auth 는 userId)에 상품 id 를 예외로 추가. 상품 단위 순서만 필요 |
| 4 | 중복·순서 | ES 문서 id = 상품 id, **외부 버전 = 원본 LSN**(`version_type=external`) → 같은 변경 재전달은 무시, 늦게 온 옛 변경은 ES 가 거절 | at-least-once(ADR 0006)를 ES 쪽에서 멱등으로. `processed_message` 같은 표가 필요 없다 |
| 5 | 삭제 | 상품은 지우지 않고 판매 중지(`on_sale`) → 문서에 남기고 검색에서 거른다. tombstone 이 오면 문서 삭제 | 4-1a 가 삭제 API 를 두지 않았다 |
| 6 | 처음 적재·다시 색인 | 커넥터 `snapshot.mode=initial` 로 기존 행(시드 포함) 적재. 색인 구조를 바꿀 때는 별칭(`products` → `products-v1`) + 새 색인 + Debezium 증분 스냅샷(signal 표)으로 다시 채운 뒤 별칭 전환 | 다시 색인 절차는 문서·스크립트로, 자동화는 하지 않음 |
| 7 | 한글 검색 | **ngram 분석기**(플러그인 없음, 공식 이미지 그대로) | nori(형태소)는 플러그인 설치 이미지를 따로 빌드해야 한다(release 이미지 11개째). 상품명 부분 일치에는 ngram 으로 충분, nori 는 한계에 적음 |
| 8 | 검색 기능 | 검색어(이름·설명), 가격 범위, 판매 중인 것만, 정렬(관련도·가격·최신), 페이지(최대 100). 로그인 없이 공개(상품 조회와 같음) | 자동완성·오타 교정·집계(facet)는 하지 않음 |
| 9 | ES 장애 | 검색만 503. 상품 목록(product-service)·주문은 그대로. 색인 소비자는 ES 가 돌아올 때까지 제자리 재시도(ADR 0012), 돌아오면 따라잡음 | 검색 결과 가격은 조금 늦을 수 있다 → 주문 때 4-1b 가 다시 확인(409)하므로 돈은 맞다 |
| 10 | 엔진·배포 | Elasticsearch 공식 이미지(단일 노드, 로컬은 보안 끔, 힙 512MB). Helm 차트에 StatefulSet 으로(ECK 오퍼레이터는 쓰지 않음). 라이선스가 걸리면 OpenSearch 로 바꿀 수 있게 클라이언트는 REST 수준만 | ECK 는 kind CI 에 무겁고 노드 하나면 이득이 작다 |
| 11 | 관측성 | 색인 지연(지금 − 원본 커밋 시각) 지표·경보, 소비자 lag 는 기존 경보 그대로 | 시나리오에서 "가격 변경 → 몇 초 안에 검색 반영"을 이 지표로 보인다 |
| 12 | 상품 관리 이력(audit) | product-service 안에서 **같은 트랜잭션**으로 `product_audit_log`(누가·언제·무엇: 등록·정보 수정·가격·판매 상태, 바뀐 값 전후)를 남김. 가격 이력(4-1a)은 그대로 두고 관리자 화면에서 함께 보여 줌 | CDC 로 만들 수도 있지만 "누가 바꿨는지"(JWT `sub`)가 테이블에 없어 열을 더 늘려야 한다. 가격 이력과 같은 방식이 단순 |

**PR 나누기 (추천)**

| PR | 범위 |
|---|---|
| 4-2a 기반 (완료, PR #82) | product_db 테이블 CDC 커넥터(compose 등록 스크립트·Strimzi `KafkaConnector`), 토픽 `product.cdc.products`, product_svc 에 replication 권한. AGENTS.md 키 규칙에 상품 id. ADR 0010 은 설계 PR(#81)에서. ES 는 4-2b 로(쓰는 search-service 와 같이 들어가야 확인할 수 있음) |
| 4-2b search-service (완료, PR #89) | ES 를 compose·Helm·CI 에 추가. 새 서비스(헥사고날, DB 없음, ES 가 저장소): CDC 소비 → 외부 버전으로 색인, 검색 API, Gateway `/api/search/**`, 색인 지연 지표. 시나리오 16(가격 변경·판매 중지가 몇 초 안에 검색에 반영, ES 중단 중 검색 503·상품 목록·주문 정상, 복구 뒤 따라잡음, 같은 변경 재전달 무시) |
| 4-2c 화면 (완료, PR #90) | 상품 목록에 검색창·필터·정렬, 결과에서 바로 담기·주문(가격은 주문 때 다시 확인) |
| 4-3a 관리 이력 (완료, PR #91) | product-service `product_audit_log`(등록·정보 수정·가격·판매 상태, 바꾼 사람 = JWT `sub`, 시각, 전·후 값을 열로). 상품 변경과 같은 트랜잭션, 값이 그대로인 요청은 남기지 않음. 기존 가격 이력은 V3 에서 가격만 옮김. 조회 `GET /admin/products/{id}/audit-log`(ADMIN, 최근부터, 페이지) |
| 4-3b 관리자 상품 화면 (완료, PR #94) | 관리자 상품 목록·수정(정보·가격·판매 상태)·상품별 관리 이력, Playwright |

**부담·한계로 적을 것**: ES 메모리(로컬 compose 전체가 약 1GB 늘어남, CI 러너는 여유 있음), 검색 결과는 최종 일관성(수 초 늦을 수 있음), ngram 이라 형태소 검색 아님, 단일 노드라 ES 고가용성 없음.

## 4-7. 후속 5 인증 재구성 설계 메모 (2026-11-25 사용자 결정, 완료: 태그 `v0.7-sso-bff`)

화면을 **사용자·관리자·인증 3개 SPA** 로 나누고, auth-service 를 **Spring Authorization Server(OIDC IdP)** 로, Spring Cloud Gateway 를 **BFF(OAuth2 클라이언트 + 토큰 릴레이)** 로 바꾼다. 서비스(리소스 서버)의 JWT 검증은 그대로다. 흐름·저장소·시크릿·라우팅·PR 나누기는 **[인증 재구성 설계](auth-sas-bff-design.md)** 에 모았다. 시작 전에 그 문서를 읽는다.

**결정 요약**
- 구성: SPA(토큰 모름) → 같은 출처 `/api/**` → SCG(세션에 토큰 보관, `TokenRelay`) → 서비스(JWKS 검증). 로그인은 SCG `oauth2Login` → SAS(`auth` 호스트), SSO 세션으로 화면 사이 재로그인 없음
- 저장: 회원·클라이언트·인가 기록은 `auth_db`(JDBC), SSO 세션(auth)과 BFF 세션(gateway)은 Redis 두 개(접두어 분리)
- 토큰: `sub` = `long userId`, `roles` 클레임 유지, access 15분, refresh 는 SAS 기본 회전(ADR 0008 재사용 탐지는 들고 오지 않음: refresh 가 브라우저에 나가지 않음)
- 클라이언트 등록: **DCR 아님, 설정 기반 고정 등록**(`gateway-web`, `gateway-admin`). `client-secret` 은 외부 변수가 최우선, 없으면 앱 밖에서 생성(compose init 컨테이너, k8s 스크립트로 Secret, 호스트 로컬은 개발용 파일), 그래도 없으면 두 앱 모두 기동 실패. auth-service 는 시작할 때 DB 에 멱등 upsert(없으면 등록, `matches` 가 다르면 해시 갱신)
- 라우팅: 두 방식을 같은 빌드로 지원: **다른 도메인이면 경로는 같고 도메인만 다르게**(기본, `example.com`·`admin.`·`auth.`), **같은 도메인이면 경로로**(`example.com/`·`/admin/`·`/auth/`, 프록시가 앞 경로를 떼고 `X-Forwarded-Prefix`, SPA 는 nginx 가 `<base href>` 주입, 이때 BFF 세션·로그인 클라이언트는 하나). 앱은 항상 루트에서 돈다. 화면 쪽 `/api/**`·`/oauth2/authorization/**`·`/login/oauth2/code/**`·`/logout` 은 SCG, 인증 쪽 `/oauth2/**`·`/.well-known/**`·`/login`·`/signup`·`/csrf` 는 auth-service, 나머지는 화면. 로그인 화면은 `/signin`(화면), 처리는 `POST /login`(auth-service)으로 나눔. **로컬 개발**은 포트(`localhost:5173/5174/5175`) + Vite 프록시, **compose** 는 Caddy + `*.localhost`, **k8s** 는 Envoy `HTTPRoute`. 주소는 `AUTH_ISSUER`(공개)·`AUTH_INTERNAL_URL`(내부)·redirect URI 설정값으로만, 세션 쿠키 이름은 `GW_SESSION`·`AUTH_SESSION` 으로 분리(설계 문서 7절)
- 구현 전 보강(설계 문서 7-3·7-4·8절): 화면은 클라이언트 이름 없이 `/oauth2/authorization/auto` 로 로그인을 시작하고 SCG 가 `ADMIN_CLIENT_HOST` 로 `gateway-web`·`gateway-admin` 을 고른다(같은 빌드가 두 방식에서 돌게). auth-service CSRF 토큰은 쿠키가 아니라 세션 ① 에(SCG `XSRF-TOKEN` 과 겹침 방지). 앞단 프록시는 들어온 `X-Forwarded-Prefix` 를 지운다(위조 방지). 로그아웃은 `return_to` 로 돌아갈 홈을 고른다(경로 방식 관리자 → `/admin/`). nginx 는 시작 스크립트로 `<base href>` 를 넣고 `BASE_PATH` 는 `/` 로 끝나야 한다. 경로가 붙은 issuer 확인 테스트는 5-1. 화면 3개 유지는 사용자 결정(2026-11-25, SSO 시연·호스트 방식 관리자 격리)
- ADR 0008·0011 의 바뀌는 부분은 5-0 에서 ADR 0017 로 대체 표시(머지된 ADR 본문은 고치지 않음). 브리프에 없던 SAS·Caddy·SPA 전환은 사용자가 정했다(2026-11-25)

| PR | 범위 |
|---|---|
| 5-0 | [ADR 0017](adr/0017-auth-sas-gateway-bff-spa.md) (결정·대체 범위, ADR 0008 일부·0011 대체 표시) |
| 5-1 | auth-service → SAS (기존 `/auth/*` API 는 5-3c 에서 지움), PR #107 |
| 5-2 | SCG BFF(`oauth2Login`·`TokenRelay`·Redis 세션·CSRF·OIDC 로그아웃), PR #108 |
| 5-3a | 사용자 SPA(`frontend/apps/web` + `packages/ui`, pnpm workspace), Vite 프록시로 로컬 개발, Gateway `GET /api/me`, BFF 로그인으로 도는 브라우저 e2e. Next 는 `frontend/next` 로 옮겨 그대로 둠 |
| 5-5 | 관리자 SPA(`frontend/apps/admin`), 공용 `packages/bff`. 순서를 5-3b 앞으로 당김(아래) |
| 5-3b | 화면 SPA nginx 이미지(`frontend/Dockerfile`, `BASE_PATH`), Helm 화면(web·admin)·edge `mode` host·path 라우트·공개 주소로 SAS·BFF 설정, kind 경로 방식 로그인 확인, Next·이미지 `frontend` 제거 |
| 5-3d | compose 전체 실행·Caddy(`CADDY_MODE` host·path)·시크릿 init, compose 경로 방식 e2e |
| 5-3c | 기존 `/auth/*` API·refresh family 제거(auth-service·Gateway 라우트) |
| 5-4 | 인증 화면(`frontend/apps/auth`) |
| 5-6 | 로그인 기기 관리 재구현(기기 = SSO 세션, 인증 화면 `/devices`), 시나리오 19, 머지 뒤 태그 |

**5-1 에서 정한 것** (설계 문서 11절 중 auth-service 몫, 추천안)
- SSO 세션(`AUTH_SESSION`) 유휴 만료 30분(`AUTH_SSO_SESSION_IDLE`). Keycloak 의 SSO Session Idle 기본값과 같다. 길게 두면 공용 PC 위험, 짧으면 화면 사이 SSO 가 자주 끊긴다
- 인가 기록 보존: 들어 있는 토큰이 모두 끝나고 1일 뒤 삭제, 1시간마다(멱등 기록 정리와 같은 모양). SSO 로그아웃 때는 그 사용자의 기록을 바로 지운다(다른 화면의 refresh 도 막힘)
- refresh token 14일. 5-1 은 갱신마다 새 토큰(회전)이었고 5-2 에서 회전을 껐다(아래). 그래서 로그인부터 14일이 절대 상한이다(ADR 0008 의 절대 30일 대신)
- 토큰 `roles` 는 토큰을 만들 때마다 DB 에서 읽는다(refresh 때 역할 변경 반영, 정지 계정은 `invalid_grant`). principal 이름 = userId 문자열 → `sub`
- (5-4 에서 바꿈) `AUTH_ISSUER` 로컬 기본값은 처음 `http://localhost:8086`(auth-service 직접)이었다. 인증 화면 SPA 가 생긴 5-4 에서 `http://localhost:5175` 로 바꾼다. 기존 `/auth/*` 토큰의 `iss`(`commerce-saga-auth`)와 서비스 검증 값은 5-2 에서 맞춘다
- 클라이언트 시크릿 k8s: 서명 키와 같은 hook Job 이 Secret `oauth-client-secrets` 를 없을 때만 만든다(설계 문서의 "k8s 스크립트" 자리. 이미 있는 Argo CD 밖 생성 방식을 그대로 씀)
- 확인한 것: Boot 4 는 전달 헤더 설정 이름이 `server.request.header.forwarded.*` 이고 `X-Forwarded-Prefix` 는 `use-prefix: true` 를 켜야 읽는다. Spring Session 쿠키 설정은 내장 서버일 때만 Boot 속성이 먹어 `CookieSerializer` 로 둔다. Security 7 은 ID 토큰 `auth_time` 을 `FactorGrantedAuthority`(PASSWORD)에서 읽는다

**순서 바꿈** (사용자 결정 2026-11-26, 5-3a 뒤): 화면은 모두 React + Vite 로 간다. Next 에 남은 것이 관리자 화면뿐이라 5-5(관리자 SPA)를 먼저 하고, Next 는 SPA 이미지로 배포를 바꾸는 5-3b 에서 지운다(이 PR 에서 지우면 5-3b 전까지 EKS 에 화면이 없다). 기존 `/auth/*` API 는 그 뒤 5-3c. 순서: 5-3a → 5-5 → 5-3b → 5-3c → 5-4 → 5-6

**5-6 에서 정한 것** (기기 단위·화면 위치는 사용자 확인 2026-11-26, 나머지 추천안. 자세히는 [시나리오 19](scenarios/19-sso-logout-devices.md))
- 기기 = SSO 세션(브라우저 하나). 로그인·가입 후 로그인 때 세션 고정 방지 다음에 기기 id 를 세션에 두고 `auth:device:<userId>`(Redis hash)에 남긴다. SAS 인가 기록에는 인가 요청 때 속성 `device_id` 를 붙인다(인가 기록 저장소를 BeanPostProcessor 로 감쌈: common 설정이 기능 패키지를 모르게)
- 기기는 SSO 세션(30분 유휴)이나 그 기기의 refresh token(14일) 중 하나라도 살아 있으면 보인다. 화면은 SSO 세션이 끝나도 refresh 로 로그인을 이어가기 때문. 둘 다 끝난 기기는 목록을 볼 때 지운다
- 다른 기기 로그아웃 = 그 SSO 세션 + 그 기기의 인가 기록 삭제. 그 브라우저의 Gateway 세션은 Gateway 소유라 건드리지 않아 access token 이 끝날 때까지(최대 15분) API 가 된다(한계로 기록)
- OIDC 로그아웃은 이 기기의 인가 기록만 지운다(5-1 은 그 사용자 전부). 기기 id 없는 옛 세션이면 예전처럼 전부
- 화면: 인증 화면 `/devices`(auth-service 를 SSO 세션 쿠키로 바로, `GET/DELETE /sessions`, CSRF 헤더). 사용자 화면 헤더 "로그인 기기" 는 Gateway `/api/me` 의 `devicesUrl`(SAS 공개 주소 + `/sessions/login`: SSO 세션이 없으면 로그인을 거쳐 돌아옴). 앞단 프록시·Vite 가 `/sessions` 를 auth-service 로
- 태그는 이 PR 머지 뒤 main 에 `v0.7-sso-bff`(후속 5 끝)

**5-4 에서 정한 것** (추천안)
- 인증 화면 `frontend/apps/auth`(Vite + React Router, 로컬 :5175): `/signin`·`/register` 두 화면, 그 밖은 `/signin` 으로. 서버 상태가 없어 TanStack Query·`packages/bff` 는 쓰지 않는다(공용 UI 만). auth-service 의 임시 화면(`SignInPageController`)은 지웠다
- 폼은 fetch 가 아니라 브라우저 폼 POST(`login`·`signup`, `<base>` 기준 상대 경로). CSRF 토큰은 화면을 열 때 `GET csrf` 본문으로 받아 숨은 필드에 넣고, 받기 전에는 제출 버튼을 막는다. 오류 문구는 auth-service 가 돌려보내는 `?error`·`error=locked`·`error=duplicate|invalid`
- `AUTH_ISSUER` 로컬 기본값을 `http://localhost:5175`(서비스·Gateway·auth-service). 인증 화면 Vite 가 SAS 경로(`/oauth2`·`/.well-known`·`/userinfo`·`/connect/logout`·`/login`·`/signup`·`/csrf`)를 auth-service 로 넘긴다(`changeOrigin: false`). 시나리오 스크립트는 auth-service(8086)를 바로 불러도 토큰 `iss` 는 설정값이라 같다
- edge·Caddy: 인증 쪽은 SAS 경로만 auth-service, 그 밖은 인증 화면(nginx, 경로 방식 `BASE_PATH=/auth/`, `/auth` → `/auth/`). auth-service 의 관리 엔드포인트는 여전히 밖에서 열리지 않는다(화면의 SPA fallback). 이미지 `auth` 를 release·kind·compose 에 더함
- 스크립트(`scripts/lib/auth.sh`·`smoke-bff-login.sh`)·통합 테스트도 화면과 같이 `GET csrf` 로 토큰을 받는다. CI 의 "관리 엔드포인트가 안 열림" 검사는 404 대신 메트릭 본문이 없는지로(부정 명령 `!` 는 `set -e` 에서 실패로 안 잡혀 `if … exit 1` 로)

**5-3c 에서 정한 것** (사용자 결정 2026-11-26)
- 기존 자체 JWT API(`/auth/*`: 가입·로그인·refresh 회전·재사용 탐지·로그아웃·기기 관리, `/.well-known/jwks.json`)와 refresh family(Redis)·관련 코드·테스트를 지웠다. Gateway 의 `/auth/**` 라우트·IP rate limit 도. auth-service 는 SAS(로그인 화면·토큰·JWKS `/oauth2/jwks`) + 가입 폼 + 로그인 실패 제한(그대로)
- 시나리오 스크립트의 토큰: SAS 에 **스크립트용 공개 클라이언트 `scripts`**(시크릿 없음, PKCE, 루프백 redirect `http://127.0.0.1/scripts/callback`, 인가 코드만·refresh 없음 = 네이티브 앱 방식 RFC 8252). `scripts/lib/auth.sh` 가 curl 로 인가 요청 → 로그인 폼 → 코드(redirect 주소에서 읽음) → 토큰 교환. 서비스는 그대로 Bearer 로 부른다. 시드 사용자가 없는 EKS 는 끈다(`AUTH_SCRIPTS_CLIENT_ENABLED=false`). 켰다 끄면 DB 에 남은 행은 직접 지운다(경고 로그)
- 시나리오 9 의 인증 부분(9a~9e, `smoke-auth.sh`)은 지우고 문서에 기록으로 남김. 9f~9i(`smoke-gateway.sh`)는 그대로. 시나리오 13 은 SAS 가입 폼 + 스크립트 클라이언트로
- 리뷰 지침(AGENTS.md)의 인증 항목을 SAS·BFF 기준으로 바꿨다

**5-3d 에서 정한 것** (추천안)
- 전체 실행은 인프라 compose 위에 얹는 파일(`infra/docker-compose.app.yml`). 서비스 이미지는 미리 만든 jar(`./gradlew bootJar`) + `deploy/docker/service.Dockerfile`, 화면은 `frontend/Dockerfile`. 밖으로는 Caddy(:80) 하나, 서비스·Gateway·SAS 는 compose 네트워크 안
- 방식은 `CADDY_MODE`(`caddy/Caddyfile.host`·`Caddyfile.path`)와 공개 주소 값들. 경로 방식은 `--env-file infra/app-path.env` 로 한 번에 바꾼다(issuer·redirect URI·홈·`ADMIN_CLIENT_HOST` 비움·관리자 `BASE_PATH`)
- 시크릿 init(`oauth-secrets-init`, alpine): 없을 때만 `gateway-web`·`gateway-admin` 시크릿 파일을 만들고 auth-service·Gateway 가 같은 볼륨을 개발용 시크릿 디렉터리로 읽는다. 서명 키 볼륨도 준비해 auth-service 가 처음 만든 키를 재시작해도 쓴다
- 검색용 `product-cdc` 커넥터는 `connectors-init`(curl 이미지가 `scripts/register-connectors.sh` 를 실행, product-service 기동 뒤)이 등록. Alloy 메트릭 수집 대상은 compose 내부 주소로 덮어씀. 80 이 아닌 포트로 띄우면 `ADMIN_CLIENT_HOST` 도 포트까지
- Caddy 는 두 방식 모두 들어온 `X-Forwarded-Prefix` 를 지우고, 경로 방식 `/auth` 에서만 다시 붙인다. `X-Forwarded-For·Proto·Host` 는 Caddy 가 자기 값으로. Gateway 는 compose 네트워크 대역을 믿는 프록시로
- CI `compose` 워크플로: 경로 방식으로 띄워 `/`·`/admin/`·SAS issuer·위조한 `X-Forwarded-Prefix` 무시·BFF 로그인(curl), 같은 볼륨으로 호스트 방식으로 다시 띄워 관리자 호스트의 `gateway-admin`·BFF 로그인

**5-3b 에서 정한 것** (추천안, EKS 방식은 사용자 확인 2026-11-26)
- 5-3b 를 둘로: 이 PR(이미지·Helm·k8s·Next 제거)과 5-3d(compose 전체 실행·Caddy·시크릿 init). Next 를 지우면서 k8s·EKS 가 화면 없이 남지 않게 이미지·차트를 함께 바꿨다
- 화면 이미지는 Dockerfile 하나(`--build-arg APP=web|admin`), `nginxinc/nginx-unprivileged`(uid 101, 8080). 시작 스크립트가 `BASE_PATH`(/ 로 시작·끝, 쓸 글자 제한)로 `<base href>` 를 바꾸고, 틀리면 기동 실패. `index.html`·화면 경로는 `no-cache`, 해시 자산은 1년, 없는 자산은 404
- Helm: `screens`(web·admin Deployment·Service 80), `edge.mode` host(호스트 3개: 화면 둘 + auth) / path(한 주소에 /·/admin/·/auth/, URLRewrite·X-Forwarded-Prefix). auth 호스트·경로는 지금 auth-service 로 다 보낸다(로그인 화면이 auth-service 의 임시 화면, 인증 화면 SPA 는 5-4)
- 공개 주소(`edge.host.*` 또는 `edge.path.url`)로 차트가 `AUTH_ISSUER`(모든 서비스), redirect URI·로그아웃 뒤 주소(auth-service upsert), `ADMIN_CLIENT_HOST`·`WEB_HOME`·`ADMIN_HOME`(Gateway), 쿠키 Secure(https 면 켬)를 만든다. edge 를 끄면(scripts/k8s-deploy.sh) 내부 주소 그대로(브라우저 로그인 없음)
- EKS: 도메인이 없어 경로 방식. 공개 주소(LB DNS)는 처음 배포 뒤 `values-eks.yaml` 의 `edge.path.url` 에 넣는다(이때는 EKS 를 띄우지 않음, 사용자 확인. 이후 EKS 에 ArgoCD 로 sync 해 뜨는 것을 확인). 비어 있으면 화면·edge 는 뜨고 로그인만 안 된다(LB 를 만들어야 주소를 알기 때문)
- kind(argocd job): 경로 방식, 공개 주소 `http://localhost`(Envoy 를 80 으로 port-forward, sudo. 다른 포트면 X-Forwarded-Proto 만 보고 Spring 이 기본 포트로 되돌려 SAS 가 돌려보내는 주소에서 포트가 빠진다). curl 로 BFF 로그인 한 바퀴(`scripts/smoke-bff-login.sh`): 화면 → Gateway → SAS 로그인 폼 → 콜백 → `/api/me`·`/api/points/me`
- release: 이미지 `web`·`admin`(공용 패키지·workspace 설정이 바뀌면 둘 다). 옛 `frontend` 이미지는 더 쓰지 않는다

**5-5 에서 정한 것** (추천안)
- 관리자 SPA 는 사용자 SPA 와 같은 구성(Vite + React Router + TanStack Query), 로컬 `localhost:5174`, 로그인 클라이언트 `gateway-admin`(Gateway 가 `ADMIN_CLIENT_HOST` 로 고름). 경로는 앱 기준 `/`·`/products`·`/products/:id`(경로 방식이면 앞에 `/admin`)
- `ADMIN` 역할이 없으면 화면 대신 "관리자만 볼 수 있는 화면"(권한 검사는 Gateway `/api/admin/**`·서비스가 토큰으로)
- 화면 공용 코드는 `packages/bff`(`/api` 호출·CSRF·401 → 로그인, `<base href>`, `/api/me`, 로그인 확인, 로그아웃 폼)와 `packages/ui`(페이지 틀·로딩 표시 추가)로 뺐다. 인증 화면(5-4)도 같이 쓴다
- 사용자 화면에서 관리자 화면으로 가는 메뉴는 두지 않는다(주소가 배포 방식마다 다르다: `admin.` 호스트 또는 `/admin/`)

**5-3 나누기·Next 제거 시점** (사용자 결정 2026-11-26, 뒤의 "순서 바꿈"으로 바뀜): 5-3 을 5-3a(사용자 SPA·로컬 개발·e2e)와 5-3b(compose·Caddy·nginx·Helm·경로 방식)로 나눈다. Next·기존 `/auth/*` 는 5-3 이 아니라 관리자 SPA 가 생기는 5-5 끝에 지운다(그 사이 관리자 화면이 없어지지 않게)

**5-3a 에서 정한 것** (설계 문서 11절, 추천안)
- 라우터 React Router(라이브러리 모드, `createBrowserRouter`, `basename` 은 `<base href>`), 데이터 TanStack Query. 서버 컴포넌트가 없어 화면마다 `useQuery`, 상태 변경은 `fetch` 후 다시 읽기
- 프론트 모노레포는 pnpm workspace(`apps/*`, `packages/*`). Turborepo 는 쓰지 않는다. `packages/ui` 는 빌드 없이 소스(tsx·css)를 내보내고 앱의 Vite·Tailwind(`@source`)가 함께 묶는다
- Next 는 5-3b 까지 `frontend/next` 로 옮겨 npm 으로 따로 돈다(workspace 밖). 이미지 이름 `frontend` 는 그대로 Next
- 화면이 지금 사용자를 알도록 Gateway 에 `GET /api/me`(세션의 `userId`·`roles`, 서비스로 넘기지 않음). 모든 화면이 로그인을 요구한다(Next 와 같다. 사용자 화면의 상품은 #338 부터 로그인 없이 본다): `/api/me` 가 401 이면 바로 로그인 시작
- 401 은 화면이 `/oauth2/authorization/auto?return_to=<지금 경로>` 로 옮긴다. 주문 Idempotency-Key 는 화면을 열 때 브라우저가 만든다(http 경로 방식에서도 되게 `crypto.randomUUID` 가 없으면 `getRandomValues`)
- 로그인 기기 관리(`/sessions`) 화면은 옮기지 않았다(5-6 에서 SSO 세션 기준으로 다시 만든다). 관리자 메뉴는 5-5
- Gateway Redis 명령 타임아웃 2초(`REDIS_TIMEOUT`, 기본 60초): SPA 는 화면을 옮길 때 진행 중인 API 를 끊는다(Next 는 서버가 불러 이런 일이 없었다). browser-e2e 에서 그 뒤 Gateway 의 세션·rate limit Redis 명령이 약 60초 응답을 못 받아 모든 요청이 멈춘 적이 있다(원인은 공유 연결에서의 취소로 추정, 재현 안 됨). 짧게 두면 그 요청만 실패하고 바로 풀린다

**5-2 에서 정한 것** (Gateway BFF, 추천안)
- issuer 통일: 기존 `/auth/*` 토큰도 `iss` = `AUTH_ISSUER`(로컬 `http://localhost:8086`). Gateway·서비스 9개는 `AUTH_ISSUER` 문자열과 `AUTH_INTERNAL_URL/oauth2/jwks` 로 검증(두 토큰은 서명 키가 같다). 지금 Next 화면(Bearer)과 BFF 세션이 5-3b 까지 함께 돈다. k8s 는 공개 주소가 생기는 5-3b 전까지 `AUTH_ISSUER=http://auth-service:8086`
- BFF 세션(`GW_SESSION`, Redis `gateway:session`) 유휴 2시간(`GATEWAY_SESSION_IDLE`): 쇼핑 중 잠깐 자리를 비워도 이어지고 공용 PC 에 오래 남지 않게. 끝나면 API 401 → 다시 로그인(SSO 세션 30분이 남아 있으면 화면 없이 통과)
- 전달 헤더: Spring 기본 처리(`forwarded.strategy=framework`)를 SCG 에서는 쓰지 않는다. 연결 주소까지 `X-Forwarded-For` 맨 왼쪽으로 바꿔 rate limit IP 가 무너지기 때문. redirect URI 는 설정값 그대로, 믿는 프록시(`GATEWAY_TRUSTED_PROXIES`)의 `X-Forwarded-Proto/Host/Port` 만 요청 주소에 반영(TLS 종료 뒤 콜백 주소 비교용). 설계 문서 7-3 에 반영
- userinfo 는 부르지 않는다(Security 7 은 주소가 등록돼 있으면 로그인 때 부른다). 역할은 ID 토큰 `roles` → 세션 권한(`/api/admin/**` 1차 검사), 서비스는 relay 된 access token 으로 다시 검사
- 서비스로 브라우저 쿠키를 넘기지 않는다(`RemoveRequestHeader=Cookie`). 서비스는 쿠키가 실린 상태 변경을 CSRF 로 거절한다(ADR 0008)
- 로그인 실패는 사용자 화면 `?login_error` 로(기본 `/login?error` 는 화면에 없는 주소)
- ~~refresh token 은 회전하지 않는다(`reuseRefreshTokens=true`): 같은 BFF 세션의 API 가 동시에 갱신하면 회전 때 늦은 쪽이 `invalid_grant` 로 세션을 끝낸다(Gateway 여러 대라 프로세스 안 잠금으로 못 막음). refresh token 은 브라우저에 나가지 않아 회전으로 탐지할 것이 없다.~~ → 후속 19 에서 회전을 켜고 Gateway 가 세션마다 갱신을 Redis 잠금으로 묶는다, 옛 토큰이 오면 그 로그인을 끊는다(ADR 0031). 갱신이 정말 거절되면(만료·SSO 로그아웃) BFF 세션을 끝내고 API 401
- 관리자 화면 고르기(`ADMIN_CLIENT_HOST`)는 스킴의 기본 포트(443·80)를 빼고 비교한다(믿는 프록시가 `X-Forwarded-Port: 443` 을 보낼 때)


- 결제 취소 응답(주문 취소)과 실제 PG 환불 사이에 시간 차가 있다(보정 주기 + 늦은 승인까지). 환불이 계속 실패하면 경고 로그와 경보(`PaymentRefundPending`). `UNKNOWN`이 오래가면 `PaymentResultUnknown`
- 보상 단계가 계속 실패하면 끝없이 재전송하고 경고 로그와 경보(`SagaCompensationStuck`)
- 멱등 기록 보존: processed_message 30일, Idempotency-Key 7일 뒤 지운다(②). 30일 넘게 지난 메시지를 DLT 에서 재처리하면 중복으로 걸러지지 않고 다시 처리된다(주문별 기록이 한 번 더 막는다, ADR 0006). 7일 지난 키로 다시 보내면 새 주문
- ~~주문 가격을 클라이언트가 보낸다~~ → 4-1b 에서 서버가 product-service 가격과 비교(다르면 409)하고 서버 가격을 스냅샷한다 (ADR 0016, 시나리오 14). 확인과 주문 트랜잭션 사이에 가격이 또 바뀌면 주문은 확인한 가격으로 들어간다(시나리오 14 설계 표)
- product-service 가 멈추면 새 주문이 503 (진행 중인 Saga 는 영향 없음, ADR 0016)
- PG 장애 동안 회로가 열리기 전(최소 10건)의 결제는 지금처럼 타임아웃 → UNKNOWN → 보정. 회로 상태는 인스턴스마다 따로(③, 시나리오 15)
- ~~주문 취소 API 없음~~ → 후속 8 에서 추가(ADR 0020, 시나리오 20). 진행 중 취소는 지금 단계 응답을 기다렸다가 보상하므로 바로 끝나지 않는다. ~~부분 취소·취소 기한은 없다~~ → 후속 12 에서 해결(ADR 0024, 시나리오 21): 완료된 주문은 완료 후 7일 안에 상품 줄 단위로 취소·반품한다(수량은 쪼개지 않음, 진행 중인 주문은 전체 취소만). 완료 후 취소는 Saga 처리 시간 지표에 다시 세지 않는다
- ~~관리자가 새로 등록한 상품은 관리자 화면에서 입고하기 전까지 재고 행이 없어, 주문하면 재고 예약 실패 → 주문 취소~~ → 후속 13 에서 재고 행이 없으면 가용 0 으로 보고 품절로 표시하며, 화면이 주문을 막고 서버도 주문 전에 409 (ADR 0025). 재고는 inventory 관리자 API 로 입고·차감한다(증감 방식, 이력, 요청 키 필수, ADR 0019). 상품이 있는지는 inventory 가 확인하지 않는다
- 목록·검색의 품절 표시(`inStock`)는 재고 이벤트 → 검색 색인이라 몇 초 늦을 수 있다(시나리오 22, CI 에서 1~2초). 상세·주문 폼은 inventory 실시간 값이고, 최종 판정은 Saga 재고 예약이다. 색인을 잃으면 `scripts/resend-stock-availability.sh`
- 주문 전 재고 확인이 실패(1초 타임아웃·오류·서킷 열림)하면 확인을 건너뛰고 주문을 받는다(fail-open, ADR 0025). 그동안 품절 주문은 지금처럼 Saga 재고 예약 실패로 취소된다. 확인과 예약 사이의 경쟁(마지막 1개를 둘이 동시에)도 Saga 가 보상한다(smoke-saga 2b)
- 쿠폰 할인액은 화면이 계산해 보내고 쿠폰 단계에서 확인한다(ADR 0028). ~~다르면(오래된 화면) 주문 접수 뒤 쿠폰 단계 실패 → 재고 해제 → 취소로 끝난다(즉시 409 가 아님, 시나리오 24b)~~ → 후속 18 에서 주문 전 쿠폰 확인으로 바로 409(ADR 0030). 확인이 실패(1초 타임아웃·오류·서킷 열림)하면 건너뛰고 지금처럼 쿠폰 단계가 판단하고, 확인과 쿠폰 단계 사이에 같은 쿠폰을 다른 주문이 먼저 쓰면 쿠폰 단계 실패 → 취소다. 부분 취소는 할인 몫만큼 덜 환불되고 쿠폰은 마지막 줄까지 취소할 때만 돌아온다. 정률·여러 장·상품 한정 쿠폰, 쿠폰 수정·회수는 없다. 인기 쿠폰 받기는 쿠폰 행 하나에 몰려 행 락을 기다린다(정확히 N 장만 증명, 시나리오 24e)
- 스케줄러 relay를 여러 인스턴스로 띄우면 같은 키의 순서가 바뀔 수 있음 → Debezium 모드에서는 WAL 커밋 순서로 나가 해소 (ADR 0005)
- Debezium 모드에서 커넥터가 멈추면(또는 없는 토픽으로 라우팅되어 막히면) replication slot이 WAL을 붙잡아 디스크가 찬다. 관찰·heartbeat는 시나리오 5에서 끝냈고, slot 적체 경보는 `ReplicationSlotLag`. `max_slot_wal_keep_size` 상한은 유실 위험 때문에 두지 않음 (ADR 0004)
- 결제 장애 주입 API 는 ADMIN 역할만 (Gateway `/api/admin/payment-faults` + payment-service `/admin/**`, A-2)
- 인증: 이미 나간 access token 은 최대 15분 유효(즉시 차단 없음). 로그인 잠금은 아이디 + 클라이언트 IP 단위라(ADR 0032) 남이 다른 IP 에서 잠그지 못하지만, 같은 IP(NAT·사무실)끼리는 서로 잠글 수 있고 여러 IP 로 30번을 채우면 아이디 전체가 15분 잠긴다. refresh token 은 회전하고 옛 토큰이 오면 그 로그인을 끊지만(ADR 0031), 공격자가 사용자보다 먼저 갱신하면 사용자의 다음 갱신 전까지(최대 access token 수명) 공격자가 API 를 쓸 수 있다. Gateway 잠금을 넘는 동시 갱신(Redis 장애·10초 넘는 갱신)은 재사용으로 걸려 그 로그인이 끊긴다
- 분류되지 않은 영구 오류는 파티션을 막는다 (의도). `ConsumerLagHigh` 경보로 잡는다
- ~~trace: 단계 타임아웃 재전송·결제 보정 후 응답은 원래 trace 에 잇지 못하고 새 trace 로 시작한다~~ → 후속 10 에서 Saga·결제 행에 마지막 trace 문맥을 저장해 같은 trace 에 잇는다 (ADR 0022, 시나리오 11d). 이 변경 전 행(문맥 없음)과 traceparent 가 없던 예전 메시지는 여전히 새 trace
- ~~수집기 Alloy 는 한 개(SPOF)~~ → EKS 는 두 개(ADR 0041, PR #253). compose·EC2·kind 기본은 하나 그대로(EC2 는 서버가 한 대). EKS 에서도 Pod 가 바뀌는 순간 판단을 기다리던 trace(10초어치)는 잃을 수 있다
- 경보 문턱값은 로컬·CI 가 시연용(짧음, 프로필 demo), EC2·EKS 는 운영 값(prod, PR #251). lag·slot 의 prod 값은 시작 값이라 처리량·디스크에 맞춰 바꾼다. 경보 전달은 Alertmanager → Discord 웹훅 하나(PR #70). 웹훅 URL 을 넣지 않으면 receiver 가 `null` 이라 전달되지 않는다. 운영 값은 ADR 0013 표

## 4-8. 미뤄 둔 작업 (2026-12-09 사용자 결정: 기록만 하고 나중에)

| 작업 | 내용 | 언제 |
|---|---|---|
| 서브도메인 고정 + EC2 Caddy 제거 | **2026-12-11 [ADR 0037](adr/0037-ec2-host-mode.md) 로 바꿈**: 도메인이 있는 곳(로컬·EC2·EKS)은 호스트 방식, 경로 방식은 도메인 없는 개발 서버를 위해 남긴다. EC2 는 **Caddy 를 남긴다**(한 서버 안의 컨테이너 롤링을 맡는다. ALB 로 하려면 포트 교대 등록·해제를 직접 짜야 하고 배포가 AWS API 에 묶인다). 방식은 사이트 설정의 `CADDY_MODE`, Caddy 는 로컬과 같은 `Caddyfile.host` 에 환경변수만 다르다. 다음 단계는 화면을 CloudFront → S3 로(web → admin → auth, 따로 결정) | 호스트 방식 전환: 진행 중 (ADR 0037). 화면 S3 는 후속 25 [ADR 0039](adr/0039-ec2-screens-cloudfront-s3.md) 제안. **2026-12-14 Caddy 제거로 다시 바꿈**: 후속 28 [ADR 0042](adr/0042-ec2-edge-single-cloudfront-no-caddy.md)(EC2 무중단은 목표가 아님, CloudFront 하나) |
| release CI 게이트 개선 | `scripts/release-ci-gate.sh` 가 마지막 배포 이후 커밋마다 CI 를 보므로, 일시 실패 하나(예: 2026-12-07 `f294a58` compose)가 남으면 뒤 커밋에서 같은 CI 가 통과해도 배포가 계속 멈춘다(그 실패를 Re-run 해서 풀었다). 워크플로별로 범위 안에서 가장 최근에 돈 실행만 보고, 통과면 같은 워크플로의 예전 실패는 무시한다(경로 필터로 안 돈 워크플로는 마지막으로 돈 커밋의 결과). 단 backend 는 바뀐 모듈만 빌드하므로 지금처럼 커밋마다 | **완료(PR #212)**. 2026-12-20 보완: 마지막 커밋의 CI 를 다시 돌려 통과하면 `release-retry` 가 멈춘 release 를 다시 돌림(release 는 main push 로만 돌아 다음 머지나 수동 실행을 기다리던 것) |
| compose 스모크 재시도 | compose CI 의 화면·경로 확인(`curl -sf … \| grep -q`)이 컨테이너가 healthy 가 된 직후 한 번만 확인해 가끔 실패한다(위 `f294a58`). 준비될 때까지 몇 초 재시도하고, 실패하면 어느 확인인지 출력 | **완료(PR #212, `scripts/lib/smoke-check.sh`)** |
| 소셜 로그인 (메모, 2026-12-21) | **[ADR 0044](adr/0044-social-login-email-verification.md) 로 정함** (4-11절) | 후속 30 |
| 배포 방식 확장 (메모) | EC2 한 대는 SSM + 스크립트 롤링(컨테이너 단위, 같은 서버 안)으로 충분하다. 2대 이상이면 CodeDeploy(인스턴스 단위 롤링, ALB 등록 해제·재등록 자동, 자동 롤백), 오토스케일은 ASG(새 인스턴스는 user-data·AMI 로 최신 release 를 스스로 받아야 함). 컨테이너 프로덕션의 EC2 기반 표준은 ECS. 어느 쪽이든 GitHub OIDC 역할의 신뢰 정책에 저장소·environment 를 적는다 | 하지 않음 (EKS 가 그 자리) |

## 4-9. EC2 콘솔 적용 현황 (2026-12-22, 후속 28 [ADR 0042](adr/0042-ec2-edge-single-cloudfront-no-caddy.md))

실제 AWS 는 콘솔로 만든 자원이다(저장소 Terraform 이 만든 것이 아님). 그래서 42-1·42-2 는 Terraform apply 대신 콘솔·CLI 로 같은 모양을 만든다. Terraform 으로 가져오기(import)는 다 끝난 뒤 따로 한다.

**42-1 끝 (2026-12-22)**
- 저장소 변수 `SCREENS_BUCKET` → deploy-ec2 가 화면 파일을 버킷의 `screens/{web,admin,auth}/` 에 올림(2026-12-20 실행 확인)
- CloudFront 배포 하나(도메인 셋 `app.`·`admin.`·`auth.`): S3 원본(원본 경로 `/screens`, OAC), 서버 경로 동작 12개(ALB 원본, CachingDisabled, AllViewer, 메서드 7개)
- 무료 요금제는 동작 5개까지라 배포를 **종량제**로 바꿈. 요금제에 딸린 WAF web ACL 은 배포에서 뗐고, 이미 지워져 있음(`list-web-acls --scope CLOUDFRONT` 빈 목록)
- 버킷 정책: CloudFront 서비스 주체에 `screens/*` 읽기 + 버킷 목록(`s3:prefix` = `screens/*`), 둘 다 조건 `AWS:SourceArn` = 이 배포. 관리자가 거부 정책에서 `s3:PutBucketPolicy` 를 뺀 뒤 넣음. 버킷에 다른 정책은 없었음
- CloudFront Function `app-spa-index`: 새 코드(`FOLDERS` + `spa-index.js`)는 DEVELOPMENT 에만 있었음 → 게시해 LIVE 로
- 기본 동작 `*` → S3: GET/HEAD/OPTIONS, 캐시 정책 `app-screens`, 원본 요청 정책 없음(AllViewer 는 Host 를 넘겨 S3 와 안 맞음), viewer request 에 `app-spa-index`
- `check-cdn.sh` 세 도메인 통과: `/`·SPA 경로 S3 + no-cache, 자산 1년 immutable, 없는 자산 404(목록 권한의 `s3:prefix` 조건으로도 404), API·OIDC 는 ALB

**42-2 끝 (2026-12-22)**
- 머지 전 준비(콘솔·CLI): 서버 경로 동작 12개의 viewer request 에 Function `app-strip-forwarded`(`strip-forwarded.js`), 대상 그룹 `app-gateway`(:8000)·`app-auth-service`(:8086)(상태 검사 `/actuator/health`), EC2 보안 그룹 8000·8086 ← ALB 보안 그룹, 443 리스너 규칙 10~14(원본 확인 헤더 + Host + 경로, 규칙당 조건 값 5개까지라 경로를 나눔), 사이트 설정에 `CDN_TRUSTED_PROXIES`·`ALERT_PROFILE=prod`, 토스 키
- 사고 한 번: 머지 전에 전환 스크립트를 돌려 옛 규칙이 뒤로 가자 대상이 unhealthy 라 API·로그인 502(화면은 S3 라 뜸) → 옛 규칙을 forward·우선순위 1 로 되돌림. 그 뒤 전환 스크립트는 두 대상 그룹이 healthy 가 아니면 멈추게 했다
- PR #265 는 main 과 충돌(`dirty`)이라 CI 가 안 돌고 있었다 → main 을 합쳐 CI·Codex 통과 후 머지
- release 는 2026-12-20 부터 막혀 있었다: #259 커밋의 backend 가 jar 다운로드 일시 실패, 게이트는 backend 를 커밋마다 본다 → 그 실행을 Re-run → release-retry 가 release 를 다시 돌림 → GHCR push `unknown blob` 일시 오류 Re-run → 성공. 그 release 는 GITHUB_TOKEN 이 띄워 deploy-ec2 가 안 떠서 손으로 돌림(PR #286 으로 고침). 12-20 이후 머지(토스 43-1~43-4a 포함)가 이때 한꺼번에 배포됨
- deploy-ec2: 결제 PG toss, 백엔드 10개 새 이미지 healthy, Caddy·화면 nginx 내림 → 두 대상 그룹 healthy 확인 → 옛 규칙 `from-cloudfront` 를 우선순위 100·고정 응답 403 으로
- 확인: `check-cdn.sh` 세 도메인 통과(위조 헤더 무시 포함), ALB 직접 접근 막힘, 가입·로그인·주문·토스 결제([시나리오 29](scenarios/29-toss-test-payment.md))

**후속 30 앞단 경로 (2026-12-24)**
- 콘솔로 CloudFront 동작 둘(`/account/*`·`/social/*`)과 ALB 443 리스너 규칙 15(두 경로 → auth-service)를 더함
- 확인: `/account/profile` 401, `/social/signup` 404(`application/problem+json`) = auth-service 까지 감. 배포 뒤 `check-cdn.sh` 세 도메인 통과. 같은 날 켠 뒤 `/csrf` 는 `emailVerification: true`, `socialProviders` 셋

**지금 모양**: 화면은 CloudFront → S3, 서버 경로 14개는 CloudFront(헤더 지움) → ALB(규칙 10~15) → Gateway :8000 · auth-service :8086. EC2 에 Caddy·화면 nginx 없음.

**적용함(2026-12-24)**: 배포 때 Gateway·auth-service 가 서비스마다 약 35~40초 끊기던 것을 [ADR 0046](adr/0046-ec2-edge-rolling-port-pair.md) B 안(호스트 포트 두 개를 번갈아)으로 바꿨다. 첫 배포는 예상대로 서비스마다 8~10초 구간에서 502 5건([시나리오 35](scenarios/35-ec2-edge-rolling.md)). 그다음 배포(PR #332)에서 auth-service 가, 그 뒤 배포에서 gateway 도 끊김 0건(35c)

**남은 순서**
1. 정리(사용자): EC2 보안 그룹 80 인바운드 삭제, 사이트 설정의 `VPC_CIDR`·`CADDY_*`·`*_BASE_PATH` 삭제(남아 있어도 해는 없음)
2. 옛 Caddy 대상 그룹·80 리스너 정리(관리자 권한 필요: `elasticloadbalancing:Delete*` 거부에서 `app-alb` 리스너·규칙·대상 그룹만 예외)
3. Terraform import 계획(CloudFront 부터, plan 에 destroy 0), 태그. ADR 0039·0042 는 채택함(2026-12-24). 0040(Loki·Tempo S3)·0041(EKS Alloy 두 개)은 실제 환경에 적용하고 확인한 뒤 채택

## 4-10. 후속 29 토스 테스트 결제 (2026-12-21 사용자 결정, [ADR 0043](adr/0043-toss-payments-test-integration.md) 채택 2026-12-22)

- 결제를 토스페이먼츠 테스트 키로(실제 돈이 나가지 않음). 주문 Saga 에 `AWAITING_PAYMENT`: 재고·쿠폰·포인트를 잡고, 사용자가 결제창에서 인증하면 order-service 가 주인·상태·금액을 보고 `Pay(paymentKey)` 를 보냄. 10분 안에 인증이 없으면 역순 보상
- payment-service 는 `PaymentGatewayPort` 뒤에 `TossPaymentGateway` 를 더하고 가짜 PG 는 남김(`payment.gateway`, 장애 시나리오는 가짜 PG)
- 단계 43-1(order·계약·스크립트) → 43-2(토스 어댑터) → 43-3(web 결제위젯) → 43-4a(EC2·EKS 키 자리, 테스트 키만) → 43-4b(실제 테스트 키로 결제 한 번·시나리오·ADR 채택, 사용자가 키를 준비한 뒤)
- 시작 전 확인: 토스 개발자센터 가입 후 개인 테스트 키가 나오는지(안 나오면 문서의 공용 테스트 키)
- 43-4b 끝(2026-12-22, [시나리오 29](scenarios/29-toss-test-payment.md)): EC2 에서 결제·승인·주문 완료, 완료 후 취소·환불, 결제 안 한 주문 10분 뒤 보상. 키는 문서의 공용 결제위젯 테스트 키(본인 개발자센터 로그에는 안 보임). 사업자 이용신청은 실결제용이라 하지 않음. 본인 상점 키로 바꾸기는 사용자 선택

## 4-11. 후속 30 소셜 로그인·이메일 인증 (2026-12-21 사용자 결정, [ADR 0044](adr/0044-social-login-email-verification.md) 제안)

- auth-service 가 Google(OIDC)·Kakao(OIDC)·Naver(OAuth2)를 중개, 토큰은 그대로 우리 것. 경로 `/social/*`
- 식별은 `user_identities(provider, provider_subject)`. 자체·소셜 가입 모두 이메일 6자리 코드 인증, 한 이메일 한 계정
- 소셜 첫 로그인의 이메일이 기존 회원과 같으면 알려 주고 코드 확인 뒤 연결. 다른 회원에 붙은 소셜 계정은 거절(병합 없음). 내 계정에서 직접 연결·해제
- 비밀번호 찾기(이메일 코드, 바꾸면 모든 기기 로그아웃)
- 메일: `MailSenderPort`, 로컬·CI 는 Mailpit, EC2 는 Resend(SMTP, 2026-12-24 사용자 결정. 그 전 계획은 SES), `no-reply@klmin.dev`·`Reply-To: help@klmin.dev`(Cloudflare Email Routing)
- 휴대폰·본인인증(CI)은 하지 않음(비용·사업자 계약)
- 44-1a 구현 메모: 가입 화면이 `POST /account/email-codes` 로 코드를 받고 `POST /signup` 에 `email`·`emailCode` 를 함께 보낸다. EC2·k8s 는 `AUTH_EMAIL_VERIFICATION_ENABLED=false`(44-5 에서 켬). 시나리오 31
- 44-1b 구현 메모: `/password-reset` 화면이 `POST /account/password-resets/codes`·`POST /account/password-resets` 를 부른다. 바꾸면 모든 기기 로그아웃·로그인 실패 횟수 초기화. 가입되지 않은 이메일에는 코드 없는 안내 메일. 시나리오 32
- 닉네임(사용자 결정, 44-2a 구현): 가입할 때 무작위 `형용사동물숫자4자리`(#334 부터 붙여 씀), 중복 허용. auth-service `/userinfo`(못 읽으면 ID token) → `/api/me` `nickname` → 헤더(#335). 변경은 44-4. 규칙은 ADR 0044 구현 메모
- 44-2b 구현 메모: `GET /social/authorization/google` → 콜백 → 회원이면 로그인, 아니면 `/social-signup`(이메일 코드 → 닉네임으로 가입 또는 기존 계정에 연결). `AUTH_GOOGLE_CLIENT_ID` 가 비면 꺼지고 버튼도 없다. EC2·k8s 는 44-5 까지 꺼 둔다. 로컬·CI 는 가짜 OIDC 서버(`infra/mock-oidc.env`). 시나리오 33
- 44-3 구현 메모: `AUTH_KAKAO_*`·`AUTH_NAVER_*` 로 회사마다 켠다. 네이버만 사용자 정보 API 의 답을 변환하고(`NaverUserService`) 가입·연결은 구글과 같다. 비즈 앱이 아니면 `AUTH_KAKAO_SCOPES=openid`. 실제 회사와의 확인은 44-5
- 44-4 구현 메모: 인증 화면 `/my-account`, API `/account/*`. 소셜 연결은 화면에서 "연결"을 눌러 세션에 남긴 표시가 있을 때만. 회원을 고칠 때는 행을 잠근다. EC2 는 `GATEWAY_ACCOUNT_PAGE=false` 로 메뉴를 감춤(44-5 에서 켬). 이메일 바꾸기는 없음. 시나리오 34
- 44-5 구현 메모: Terraform `email_verification`(이메일 인증·내 계정 메뉴), `mail_smtp`(Resend, 없으면 SES), `social_providers`(회사별 client-id). 시크릿은 SecureString `/commerce-saga/ec2/smtp-password`·`/commerce-saga/ec2/<회사>-client-secret`. Terraform 기본은 꺼짐. 실제 AWS 는 콘솔로 만들어 `terraform apply` 를 하지 않고(4-9절) 콘솔에서 켰다(2026-12-24): 메일 Resend, 소셜 세 회사(Kakao 는 `openid` 만). 세 회사 실제 로그인·한 계정에 연결까지 확인(사용자). 남은 것: 실제 메일함에 코드가 오는지·연결 해제 확인 → ADR 채택. 순서는 deploy/ec2/README.md "이메일 인증·소셜 로그인"
- 메일을 Resend 로 바꾼 이유(2026-12-24): SES 샌드박스 해제가 AWS 계정 전체의 심사다. SES 준비(identity `klmin.dev`·DKIM·MAIL FROM, 2026-12-23 확인)는 남아 있어 `MAIL_SENDER=ses` 로 돌아갈 수 있다
- 단계 44-1a(이메일 인증, 구현) → 44-1b(비밀번호 재설정, 구현) → 44-2a(닉네임, 구현) → 44-2b(Google·연결, 구현) → 44-3(Kakao·Naver, 구현) → 44-4(내 계정 화면, 구현) → 44-5(EC2 메일·앱 등록, 켬). 후속 29 다음
- AWS: kyungmin 에 `klmin.dev` identity 한정 SES 권한 요청(2026-12-21). 앱 서버 역할에는 켤 때 SMTP 비밀번호·client secret 파라미터의 `ssm:GetParameter` 를 더한다

## 4-12. 후속 31 환불 상태 (2026-12-22 사용자 결정, [ADR 0045](adr/0045-refund-status-events.md) 채택)

- 배경: 주문 취소는 결제 서비스가 취소 요청을 기록하자마자 응답하고 PG 환불은 보정이 따로 한다. 그래서 주문은 "취소됨"인데 돈이 돌아갔는지 주문만 봐서는 모른다. PG 가 영구 거절하면 끝없이 다시 보낸다(시나리오 29 뒤 확인)
- Saga 는 그대로(보상은 PG 에 묶이지 않음). 결제 서비스가 `RefundStarted`·`RefundCompleted`·`RefundFailed` 를 새 토픽 `payment.events`(키 orderId, outbox)에 발행
- order-service 는 읽기 모델 `order_refunds`(주문·취소 건별 `PENDING`·`REFUNDED`·`FAILED`)를 두고 주문 조회에 싣는다. 화면은 "환불 처리 중 / 환불 완료(영업일 3~7일) / 환불 지연"
- 토스 취소의 4xx(일시 오류 코드 제외)는 영구 거절: 결제 `REFUND_FAILED`·부분 환불 `FAILED`, 재시도 멈춤, 경보 `PaymentRefundFailed`, 관리자 재시도 API. 기존 `PaymentRefundPending` 경보에 부분 환불도 센다
- 45-1 구현 메모: 환불마다 재시도 횟수(`refund_retries`·`retries`, V11)를 두고 PG 멱등 키에 붙인다. 토스는 같은 멱등 키에 처음 응답을 돌려줄 수 있어, 거절된 환불을 같은 키로 다시 보내면 계속 거절된다. 부분 환불은 보내기 전 취소 내역을 조회하므로 키가 달라도 두 번 환불되지 않는다
- 45-2 구현 메모: 전체 환불은 `refund_id` 자리에 주문 id(응답에서는 `cancellationId: null`). `REFUNDED` 는 끝이라 늦은 이벤트가 되돌리지 않는다. PG 거절 사유는 DB 에만 두고 API 로 내보내지 않는다. 주문 목록에는 싣지 않는다(상세만)
- 단계 45-1(계약·결제 서비스, 구현) → 45-2(order 읽기 모델·API, 구현) → 45-3(web, 구현) → 45-4(시나리오 30: 가짜 PG 환불 거절·재시도 추가, EC2 토스 취소 → "환불 완료" 확인). 모두 끝났다

## 6. 작업 방식 (매 PR 동일)

1. main에서 `feat/…` 등 브랜치 → 작업 → 바뀐 모듈 빌드·테스트 (Docker 켜고 Testcontainers 포함)
2. e2e 시나리오가 있으면 로컬에서 한 번 돌려 본다
3. PR → **Codex 리뷰(지적 없음) + CI 전부 통과 후** squash 머지. 지적이 나오면 고쳐 push하면 재리뷰가 자동으로 돈다
4. 단계가 끝나면 태그 (`v0.3-reliability`)

커밋·PR은 `klmin` 이름, 한국어, Conventional Commits. 설정·테스트에 실제 비밀값 금지.

## 7. 로컬에서 이어서 돌리기

```bash
docker compose -f infra/docker-compose.yml up -d --wait     # Postgres, Kafka, Kafka UI(8989), 토픽·DB 초기화, Tempo(3210, OTLP 4328)·Prometheus(9091)·Grafana(3030), Redis(6380)
./gradlew build                                             # 전체 빌드·테스트
./gradlew :services:inventory-service:bootRun               # 8082 (point 8083, payment 8084, order 8081, notification 8085, auth 8086, gateway 8000)
scripts/smoke-saga.sh                                       # 시나리오 0·1 + IDOR
scripts/smoke-redelivery.sh snapshot|verify                 # 시나리오 3 (순서는 스크립트 머리말)
scripts/smoke-poison.sh                                     # 시나리오 6
SAGA_STEP_TIMEOUT=10s SAGA_MAX_RESENDS=3 SAGA_TIMEOUT_SCAN_INTERVAL=1s ./gradlew :services:order-service:bootRun  # 단계 타임아웃을 짧게 (기본 30s·3·5s)
scripts/smoke-service-down.sh                               # 시나리오 4 (point-service 를 내렸다 올림. Windows 는 POINT_STOP_CMD·POINT_START_CMD)
PG_CLIENT_TIMEOUT=3s PAYMENT_RECONCILE_INTERVAL=1s ./gradlew :services:payment-service:bootRun   # 결제 보정 주기를 짧게
scripts/smoke-payment-timeout.sh                            # 시나리오 2 (order-service 는 SAGA_PAYMENT_MAX_RESENDS=2 도)
scripts/dlt.sh list inventory.command.DLT                   # DLT 확인
scripts/smoke-tracing.sh                                    # 시나리오 11 (trace 는 Grafana http://localhost:3030 → Explore → Tempo)
scripts/smoke-alerts.sh                                     # 시나리오 12 (경보는 http://localhost:9091/alerts, 대시보드는 Grafana commerce-saga)
AUTH_REFRESH_GRACE=2s ./gradlew :services:auth-service:bootRun   # 동시 refresh 유예를 짧게 (기본 20s)
GRACE_WAIT=3 scripts/smoke-auth.sh                          # 시나리오 9 인증 (가입·로그인·회전·재사용 탐지·잠금)
scripts/smoke-gateway.sh                                    # 시나리오 9 Gateway·소유권 (gateway 를 GATEWAY_USER_RATE=5 GATEWAY_USER_BURST=10 으로 띄우면 429 확인)
```

outbox relay 는 기본이 Debezium 이라, 서비스를 띄운 뒤 커넥터를 등록해야 주문·가입이 된다 (infra 를 띄우면 connect 도 뜬다):

```bash
scripts/register-connectors.sh                              # 서비스가 한 번 떠서 outbox 테이블이 생긴 뒤. RUNNING 까지 기다림
OUTBOX_RELAY_ENABLED=true ./gradlew :services:order-service:bootRun   # Connect 없이 돌리려면 outbox 를 쓰는 여섯 서비스를 모두 이렇게 (스케줄러 relay)
scripts/register-connectors.sh status                       # 커넥터·태스크 상태 (Kafka UI 의 Kafka Connect 메뉴에서도 보인다)
scripts/smoke-connector-outage.sh                           # 시나리오 5 (커넥터 stop → 주문 → resume)
scripts/smoke-connector-first-start.sh                      # 시나리오 5b (첫 offset 저장 전에 Connect 강제 종료)
scripts/measure-relay.sh                                    # 시나리오 7 (두 모드에서 각각 돌려 비교)
```

- 커넥터 하나 멈추기·재개: `curl -X PUT localhost:8088/connectors/<이름>/stop` / `.../resume` (stop은 태스크를 내리고 slot이 비활성이 된다. pause는 태스크가 연결을 쥔 채 멈춘다)
- slot 적체: `select slot_name, active, pg_size_pretty(pg_wal_lsn_diff(pg_current_wal_lsn(), confirmed_flush_lsn)) from pg_replication_slots`
- 스케줄러 relay 로 쓰던 로컬 볼륨이면 커넥터를 등록한 뒤 outbox 를 쓰는 DB 여섯 개에 `scripts/resend-leftover-outbox.sql` 을 한 번씩 돌린다. 못 보낸 행이 남아 있으면 커넥터는 읽지 않는다(compose 전체 실행은 `outbox-leftover-init` 이 한다)
- 기존 로컬 볼륨에서는 `up -d`를 한 번 다시 해야 heartbeat 토픽이 생긴다(`kafka-init`). 토픽이 없으면 커넥터가 heartbeat 발행에서 막힌다
- 커넥터 설정(json)을 바꾼 뒤에는 `scripts/register-connectors.sh`를 다시 돌리면 된다(PUT, 멱등). STOPPED 상태에서는 먼저 `resume`

- 순서: 서비스 기동(Flyway가 outbox 생성) → 커넥터 등록 → 트래픽. 이 모드는 outbox를 넣고 바로 지우므로 **slot이 생기기 전에 쓴 메시지는 발행되지 않는다**. slot이 없으면 서비스가 기동 때 WARN을 남긴다(`DebeziumSlotCheck`)
- 커넥터를 등록한 채로 서비스를 스케줄러 모드로 띄우면 두 relay가 같은 메시지를 두 번 보낸다(id 같음 → 컨슈머가 걸러 결과는 같지만 의도한 상태가 아님). 로컬에서 모드를 바꿀 때는 서비스를 모두 내리고 `down -v`로 새로 시작하는 게 가장 단순하다
- 모드는 기동 때 정해진다(`@ConditionalOnProperty`, `OutboxWriter`). 서비스를 내리지 않고 바꾸려면 인스턴스를 하나씩 재시작하는 롤링이 되고, 그동안 두 모드가 섞인다. 규칙 하나: **`false` 인스턴스가 하나라도 떠 있거나, 그 인스턴스들이 쓴 메시지를 커넥터가 아직 다 발행하지 못한 동안 커넥터(와 slot)를 지우지 않는다.** 그 인스턴스는 넣고 바로 지우므로 WAL을 읽는 커넥터만 발행할 수 있다. 겹치는 구간의 중복은 컨슈머가 거른다
  - 스케줄러 → Debezium: 커넥터 등록 → 인스턴스를 하나씩 `false`로 교체 → 마지막 `true` 인스턴스는 outbox 0행을 확인한 뒤 내린다(커넥터는 등록 전부터 있던 행을 보내지 않는다, ADR 0004 위험 5)
  - Debezium → 스케줄러: 커넥터를 둔 채 인스턴스를 하나씩 `true`로 교체 → `false` 인스턴스가 모두 정상 종료된 뒤(진행 중 트랜잭션 완료) 그 서비스 DB에서 기준 위치를 기록: `select pg_current_wal_lsn()` → 커넥터가 그 위치까지 발행·확인할 때까지 기다림: `select confirmed_flush_lsn >= '<기준 위치>'::pg_lsn from pg_replication_slots where slot_name = '<서비스>_outbox_slot'` 이 `t` (heartbeat 10초마다 위치가 앞으로 간다) → 커넥터 삭제(`curl -X DELETE localhost:8088/connectors/<이름>`), 필요하면 아래처럼 slot 삭제
  - 적체가 "줄어드는 것"만 보고 지우면 안 된다. 일부만 읽은 상태일 수 있고, 남은 메시지는 outbox 행이 이미 지워져 스케줄러도 되살리지 못한다
  - 거꾸로(커넥터·slot을 먼저 지우고 인스턴스 교체) 하면 아직 `false`인 인스턴스가 그사이 쓴 메시지는 outbox에도 WAL을 읽을 slot에도 없어 **사라진다**
- 커넥터를 지워도 slot은 DB에 남아 WAL을 붙잡는다. 다시 등록하지 않을 거면 `select pg_drop_replication_slot('<서비스>_outbox_slot')`

- 실행 jar(`java -jar`)는 JDK 25가 필요하다. PATH의 java가 더 낮으면 JDK 25 경로로 직접 실행하거나 `JAVA_HOME`을 지정한다 (`bootRun`은 Gradle 툴체인이 알아서 맞춘다)
- Windows Git Bash에서 `docker compose exec … /opt/kafka/…`는 경로가 윈도 경로로 바뀌므로 `MSYS_NO_PATHCONV=1` (스크립트에는 이미 들어 있다)
- 로컬 Kafka·DB에 이전 단계 데이터가 남아 있으면 시나리오 3이 "응답 재발행"으로 실패할 수 있다(ADR 0006 배포 경계). 깨끗이 다시 하려면 `docker compose -f infra/docker-compose.yml down -v` (로컬 데이터 삭제)
