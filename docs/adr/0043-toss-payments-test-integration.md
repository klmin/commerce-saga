# ADR 0043. 결제를 토스페이먼츠 테스트 결제로: 주문 Saga 에 "결제 대기" 단계를 두고, 사용자가 결제창에서 인증한 뒤 결제 서비스가 승인한다

- 상태: 채택 (2026-12-22, EC2 에서 토스 테스트 결제·취소 확인 [시나리오 29](../scenarios/29-toss-test-payment.md))
- 날짜: 2026-12-21
- 잇는 것: [PROGRESS 4-10절](../PROGRESS.md) "후속 29 토스 테스트 결제"

## 배경

지금 결제는 payment-service 안의 가짜 PG(`FakePaymentGateway`)가 받는다. 흐름은 서버 안에서 끝난다.

```
주문 생성 → RESERVING_STOCK → USING_COUPON → USING_POINT → PAYING(Pay → PG 승인) → COMPLETED
```

- 장애 주입(지연·실패·타임아웃)으로 결과 모름(`UNKNOWN`) → 조회로 확정(ADR 0007), 서킷 브레이커(#76), 부분 환불(ADR 0024)까지 보여 준다
- 하지만 실제 PG 는 **사용자가 결제창에서 인증한 뒤에야** 서버가 승인할 수 있다. 지금 흐름에는 이 "사용자를 기다리는 단계"가 없어서, 실제 PG 를 붙이면 그대로 쓸 수 없다

토스페이먼츠는 테스트 키(`test_ck_…`·`test_sk_…`)로 결제하면 실제 돈이 나가지 않고, 결제창·승인·조회·취소 API 를 실제와 같이 쓸 수 있다(사용자 결정 2026-12-21: 토스 테스트 결제를 붙인다).

## 결정

### 1. 흐름: Saga 에 `AWAITING_PAYMENT` 를 넣고, 결제 인증 결과를 주문 서비스가 받아 `Pay` 를 보낸다

```
주문 생성 → RESERVING_STOCK → USING_COUPON → USING_POINT → AWAITING_PAYMENT ─(사용자 결제 인증)→ PAYING → COMPLETED
                                                                  │
                                              결제창 → 토스 → successUrl(paymentKey, orderId, amount)
                                                                  │
                                              web → BFF → order-service POST /api/orders/{id}/payment
```

- 재고·쿠폰·포인트를 먼저 잡고 결제를 기다린다. 결제창을 띄운 사이에 재고가 사라지지 않는다
- 화면은 주문이 `AWAITING_PAYMENT` 가 되면 결제창(결제위젯)을 띄운다. 결제할 금액(현금)과 주문 이름은 주문 조회 응답에 둔다
- 인증이 끝나면 토스가 `successUrl` 로 `paymentKey`·`orderId`·`amount` 를 붙여 돌려보낸다. 화면은 이것을 order-service 로 보낸다
- order-service 는 **주문 주인**(토큰 `sub`)인지, 상태가 `AWAITING_PAYMENT` 인지, **금액이 주문의 현금과 같은지** 확인한 뒤 `PAYING` 으로 바꾸고 `Pay` 를 보낸다(상태 + outbox 한 트랜잭션). 금액을 확인하지 않으면 화면에서 금액을 바꾼 요청이 승인될 수 있다
- 같은 요청이 두 번 오면(새로고침): 이미 `PAYING` 이후이고 `paymentKey` 가 같으면 200, 다르면 409
- 현금이 0 인 주문(포인트·쿠폰으로 다 냄)은 지금의 `PAYING` 처럼 `AWAITING_PAYMENT` 도 건너뛴다
- 서비스 간 상태 변경은 그대로 메시지(`Pay`)로만 한다. 사용자 → order-service 는 Gateway 를 지나는 보통 API 다(AGENTS.md 규칙 그대로)

### 2. 결제 대기 타임아웃: 사용자가 결제하지 않으면 역순 보상

- `AWAITING_PAYMENT` 는 다시 보낼 커맨드가 없다. `saga.timeout.awaiting-payment`(기본 10분, 토스가 인증 뒤 승인을 받는 제한 시간과 맞춘다) 동안 결제 인증이 오지 않으면 포기하고 `REFUNDING_POINT` 부터 역순 보상한다(ADR 0007 과 같은 길)
- 이 단계에서는 결제 승인을 부르지 않았으므로 돈이 나가지 않았다. 그래서 `CANCELLING_PAYMENT` 는 거치지 않는다. 인증만 하고 승인되지 않은 결제는 토스 쪽에서 만료된다
- 포기한 뒤에 늦게 온 결제 인증은 409 로 거절한다(상태가 `AWAITING_PAYMENT` 가 아님). 사용자 취소(ADR 0020)도 이 단계에서는 바로 보상으로 간다
- 결제창의 실패·닫기(`failUrl`)는 주문을 바로 취소하지 않는다. 다시 결제할 수 있게 두고, 타임아웃이나 사용자 취소로 끝낸다

### 3. 메시지 계약: `Pay` 에 `paymentKey` 를 더한다

- `Pay(orderId, userId, amount, paymentKey)`. 가짜 PG 는 받은 값을 거래 id 로 쓴다. 필드를 더하는 것이라 이전 메시지는 `paymentKey` 없이 읽힌다. 배포 때 `PAYING` 에 있던 Saga 는 가짜 PG 로만 끝낼 수 있으므로, 토스로 바꾸는 배포는 진행 중인 결제가 없을 때 한다
- 응답(`PaymentApproved`·`PaymentFailed`)은 그대로다

### 4. payment-service: `PaymentGatewayPort` 뒤에 `TossPaymentGateway` 를 더하고, 가짜 PG 는 남긴다

| 지금 포트 | 토스 API | 멱등 |
|---|---|---|
| `approve` | `POST /v1/payments/confirm` (`paymentKey`, `orderId`, `amount`) | `Idempotency-Key` = 주문 id |
| `inquire` | `GET /v1/payments/{paymentKey}` | 조회 |
| `refund` | `POST /v1/payments/{paymentKey}/cancel` | `Idempotency-Key` = 주문 id |
| `refundPartially` | 같은 API + `cancelAmount` | `Idempotency-Key` = 환불 id(ADR 0024) |

- `approve` 에 `paymentKey` 가 들어간다. 환불·조회는 저장된 거래 id(= `paymentKey`)를 쓴다
- 결과 분류는 지금 계약을 따른다(ADR 0007)
  - 토스가 거절 코드로 답함(카드 거절·잔액 부족 등 4xx) → `DECLINED`
  - 타임아웃·5xx·429·연결 실패, 4xx 중 일시 오류(`PROVIDER_ERROR`·`ALREADY_PROCESSING_REQUEST`·`IDEMPOTENT_REQUEST_PROCESSING` 등) → `UNKNOWN` → 결제 보정이 `inquire` 로 확정
  - 이미 처리된 결제(`ALREADY_PROCESSED_PAYMENT`) → `UNKNOWN` → `inquire` 로 결과를 읽는다
- 서킷 브레이커(`CircuitBreakingPaymentGateway`)는 그대로 승인만 감싼다
- 어느 PG 를 쓸지는 설정 `payment.gateway`(`fake` | `toss`, 기본 `fake`)로 고른다. 로컬·CI·장애 시나리오(2·12·15 등)는 가짜 PG 그대로다. 토스는 지연·장애를 주입할 수 없어 시나리오를 대신할 수 없다
- 비밀 키(`TOSS_SECRET_KEY`)는 저장소에 두지 않는다. EC2 는 SSM 파라미터, EKS 는 Secret. 클라이언트 키(`test_ck_…`)는 공개 값이라 화면 빌드 설정으로 둔다
- 가상계좌처럼 나중에 입금되는 결제수단은 받지 않는다(카드·간편결제만). 그래서 웹훅은 두지 않고, 결과 확정은 지금처럼 조회로 한다

### 5. 가짜 PG 에서도 같은 흐름

- 흐름을 둘로 나누지 않는다. 가짜 PG 일 때도 Saga 는 `AWAITING_PAYMENT` 에서 기다린다
- 화면은 가짜 PG 일 때 결제위젯 대신 "테스트 결제" 버튼 하나를 띄워 임의의 `paymentKey` 로 같은 API 를 부른다
- 스모크·시나리오 스크립트는 주문 뒤 결제 인증 API 를 한 번 더 부른다(`scripts/lib` 에 함수 하나)

## 고려한 다른 안

- **결제를 Saga 맨 앞에(인증·승인 먼저, 재고는 나중)**: 결제창을 먼저 띄울 수 있지만, 승인 뒤 재고가 없으면 결제 취소(환불)가 기본 경로가 된다. 재고·포인트를 먼저 잡고 결제하는 지금 순서를 유지한다
- **successUrl 을 payment-service 가 받아 바로 승인**: 한 번 덜 거치지만, Saga 가 모르는 사이에 돈이 움직인다. 타임아웃으로 보상 중인 주문의 결제가 승인될 수 있다. order-service 가 상태를 보고 `Pay` 를 보내야 "포기한 뒤 늦은 결제"를 막을 수 있다
- **결제 인증만 화면에서, 승인은 화면이 직접 토스 호출**: 비밀 키가 화면에 나가야 해서 안 된다
- **가짜 PG 일 때는 지금 흐름(대기 없음), 토스일 때만 대기**: 시나리오 스크립트는 그대로지만 Saga 경로가 둘이 되어, CI 가 실제 운영 경로를 검사하지 않는다
- **PortOne 같은 통합 결제 서비스**: PG 여러 곳을 바꿔 낄 수 있지만, 여기서는 PG 하나로 충분하고 이미 `PaymentGatewayPort` 가 그 역할을 한다

## 남는 한계

- 사용자가 결제창에서 머무는 동안(최대 10분) 재고·쿠폰·포인트가 잡혀 있다. 인기 상품에서는 결제하지 않은 주문이 재고를 막을 수 있다
- 토스는 장애를 주입할 수 없으므로, 타임아웃·서킷 브레이커·늦은 승인은 계속 가짜 PG 로만 검증한다. 토스 어댑터는 WireMock 으로 응답 형태(거절 코드·5xx·지연)를 검사한다
- 테스트 키로는 실제 카드 승인 규칙(한도·할부 등)을 확인하지 않는다
- 기존 시나리오 스크립트가 모두 결제 인증 호출을 하나씩 더 해야 한다

## 구현 메모

| 단계 | 내용 |
|---|---|
| 43-1 | order-service: `AWAITING_PAYMENT`, 결제 대기 타임아웃, `POST /api/orders/{id}/payment`(주인·상태·금액), 주문 조회에 결제 금액·이름. 계약 `Pay.paymentKey`. 가짜 PG 그대로. 시나리오 스크립트에 결제 인증 호출 |
| 43-2 | payment-service: `TossPaymentGateway`(RestClient, 타임아웃, 응답 분류), `payment.gateway` 설정, WireMock 테스트. 비밀 키는 환경 변수 |
| 43-3 | web: 결제위젯, `successUrl`·`failUrl` 화면, 가짜 PG 일 때 "테스트 결제" 버튼 |
| 43-4a | EC2(Terraform·deploy)·EKS(차트)에 `payment.gateway=toss` 와 클라이언트 키·비밀 키 자리. 기본은 가짜 PG 그대로 |
| 43-4b | 실제 테스트 키로 켜고 토스 테스트 결제 한 번, 시나리오 문서, 문서로 확인하지 못한 것 확인, ADR 채택 |

- 토스 API 의 경로·필드·에러 코드·승인 제한 시간은 구현할 때 공식 문서(docs.tosspayments.com)로 다시 확인한다
- 43-1 에서 정한 것
  - 화면의 "테스트 결제" 버튼(5절)은 43-3 에서 앞당겼다. 버튼 없이는 브라우저 e2e 의 주문이 결제 대기에서 멈춘다
  - 409 는 `code`(`NOT_AWAITING_PAYMENT`·`PAYMENT_KEY_MISMATCH`·`AMOUNT_MISMATCH`)로 나눈다. 진행 기록 `PAYMENT_SUBMITTED`(결제 단계로 감), `PAYMENT_WAIT_EXPIRED`(결제 대기 시간 지남)
  - 결제 대기 시간 지남은 서비스 장애가 아니므로 `TIMEOUT_GIVE_UP` 과 나눠 `SagaTimeoutGiveUp` 경보에 세지 않는다
  - 멈춘 Saga 스캔은 결제 대기를 `awaiting-payment` 기준으로 따로 고른다. 사용자가 결제창에 머무는 Saga 가 스캔마다 걸려 정말 멈춘 Saga 를 밀어내지 않게
  - 지표 `commerce.saga.active`·`oldest.active.age` 에서 결제 대기는 `phase="awaiting_user"`(멈춘 Saga 경보는 `forward` 만 본다). 결제 대기를 지난 뒤 단계(결제·보상)의 나이는 대기를 벗어난 때(`order_sagas.awaiting_payment_ended_at`: 결제 인증·시간 지남·취소)부터 잰다
  - `order_sagas.payment_key`: 결제 단계의 `Pay` 재전송과 같은 결제 인증의 재요청 확인에 쓴다(V13)
- 43-2 에서 정한 것
  - 조회는 주문 id 가 아니라 paymentKey 로 한다(`GET /v1/payments/{paymentKey}`). 결제위젯 시크릿 키로 주문 id 조회를 쓸 수 있는지 문서가 엇갈려서. 그래서 payment-service 도 결제 인증 키를 저장한다(`payments.payment_key`, V10). 조회한 결제의 `orderId` 가 우리 주문과 다르면 남의 결제 인증 키라 거절
  - `PaymentGatewayPort` 는 PG 가 쓰는 식별자를 함께 받는다: `approve(…, paymentKey)`, `inquire(orderId, paymentKey)`, `refund(orderId, transactionId)`, `refundPartially(orderId, transactionId, refundId, amount)`. 가짜 PG 는 지금처럼 주문 id 만 쓴다. 토스 거래 id = paymentKey(최대 200자, `transaction_id` 를 200자로)
  - 조회 상태: `DONE`·`PARTIAL_CANCELED`·`CANCELED` → 승인, `ABORTED`·`EXPIRED` → 거절, `READY`·`IN_PROGRESS` 등 → 아직(보정이 `not-found-after` 뒤 거절로 확정), `NOT_FOUND_PAYMENT` → 없음
  - 취소: 전체는 `Idempotency-Key` = 주문 id, 부분은 환불 id. `ALREADY_CANCELED_PAYMENT` 는 끝난 것으로, 그 밖의 실패는 예외 → 보정이 다음 주기에 같은 키로 다시
  - 멱등 키는 15일·같은 API 키 안에서만 중복을 막는다. 그래서 부분 취소는 취소 사유에 환불 id 를 남기고(`partial refund <id>`), 보내기 전에 결제의 취소 내역에서 그 사유를 찾아 있으면 보내지 않는다(전체 취소는 다시 보내도 `ALREADY_CANCELED_PAYMENT`)
  - 승인 오류 본문을 읽지 못하면(잘림·타임아웃) 어떤 코드였는지 모르므로 거절이 아니라 결과 모름
  - `paymentKey` 없는 `Pay`(토스로 바꾸기 전 메시지)는 토스가 승인할 수 없으므로 거절(돈 안 나감)
  - 설정: `payment.gateway`(`PAYMENT_GATEWAY`, 기본 `fake`), `payment.toss.secret-key`(`TOSS_SECRET_KEY`, toss 인데 비면 기동 실패, `toString` 에 남기지 않음), `base-url`, `connect-timeout` 3s, `read-timeout` 10s. 서킷 브레이커는 고른 PG 의 승인을 감싼다
  - 테스트는 WireMock 대신 저장소의 다른 HTTP 어댑터처럼 JDK `HttpServer` 로 토스를 흉내 낸다(의존성 없이 지연·오류 응답까지)
  - 문서로 확인하지 못한 것(43-4b 에서 테스트 키로 한 번 확인): 인증 뒤 승인하지 않은 주문 id 를 다시 결제창에 쓸 수 있는지, 같은 멱등 키에 다른 본문을 보냈을 때의 응답
- 43-4b 에서 확인한 것 (2026-12-22, [시나리오 29](../scenarios/29-toss-test-payment.md))
  - EC2 에서 결제 대기 → 결제위젯 → 토스 샌드박스 결제창 → 사용자 인증 → 승인 → 주문 완료, 완료 후 취소 → 토스 취소 → 환불 완료, 결제하지 않은 주문은 10분 뒤 보상
  - 키는 토스 문서의 공용 테스트 키(결제위젯용 `_docs_`)로 확인했다. 공용 키의 결제는 토스의 공용 테스트 상점에 남아 본인 개발자센터 로그에 보이지 않는다. 본인 상점의 결제위젯 테스트 키로 바꾸는 것은 사용자가 정한다(사이트 설정·SecureString 만 바꾸고 다시 배포). 바꾸기 전 공용 키로 결제한 주문은 바꾼 뒤 취소할 수 없으므로 먼저 정리한다
  - 클라이언트 키 끝에 복사된 `.` 하나로 위젯이 401 로 뜨지 않았다 → `deploy.sh` 가 클라이언트 키 형식도 검사(PR #287)
  - "문서로 확인하지 못한 것" 두 가지는 이번에 확인하지 못했다. 둘 다 지금 구현이 보수적으로 다룬다(같은 주문의 결제창은 화면이 다시 열 수 있게 두고, 멱등 키는 주문 id·환불 id 로 본문이 같다). 본인 상점 키로 바꿀 때 본다
- 43-3 에서 정한 것
  - 화면은 결제창 종류를 빌드 설정이 아니라 서버에서 받는다: `GET /api/payments/checkout` → `{gateway: fake}` 또는 `{gateway: toss, clientKey}`(4절의 "클라이언트 키는 화면 빌드 설정"을 바꿈). 화면 이미지·S3 정적 파일을 환경마다 다시 빌드하지 않고, 서버의 `payment.gateway` 와 화면의 결제창이 어긋나지 않게. 토스인데 `payment.toss.client-key`(`TOSS_CLIENT_KEY`)가 비면 payment-service 가 뜨지 않는다
  - 결제위젯: `@tosspayments/tosspayments-sdk` v2 `widgets({customerKey: ANONYMOUS})`(사용자 id 를 토스에 보내지 않음) → `setAmount` → 결제수단·약관 → `requestPayment({orderId, orderName(100자까지), successUrl, failUrl})`. StrictMode 로 두 번 그려지는 것은 그린 위젯을 `destroy` 하고 자리 id 를 나눠 막는다
  - 돌아오는 주소 `/orders/:id/payment/success`·`/fail`. 성공은 쿼리의 `orderId` 가 경로와 같고 키·금액이 맞을 때만 `POST /orders/{id}/payment` 를 한 번(새로고침해도 같은 키라 200), 그 뒤 주문 화면으로. 실패는 토스 문구를 텍스트로 보이고 주문으로 돌아가 다시 결제(결제창을 닫은 `PAY_PROCESS_CANCELED` 는 "결제를 취소했습니다")
  - 브라우저 e2e·스모크는 가짜 PG 그대로(테스트 결제 버튼). 결제위젯은 SDK 를 흉내 낸 단위 테스트로 본다
- 43-4a 에서 정한 것
  - 키는 **결제위젯 연동 키의 테스트 키만** 받는다: 클라이언트 `test_gck_…`, 비밀 `test_gsk_…`. 라이브 키(실결제)와 API 개별 연동 키(`test_ck_`, 결제위젯에 못 씀)는 Terraform 변수 검사·차트 렌더링·`deploy.sh` 가 거절한다. 실수로 실결제가 켜지지 않게 배포 단계에서 막는다(앱은 키 종류를 모른다)
  - (2026-12-22 덧붙임) 결제위젯 연동 키는 전자결제 신청(사업자번호) 뒤에만 나오고, 신청 전에는 문서의 공용 키(`_docs_`)뿐이라 내 개발자센터 API 로그에 남지 않는다. 가입만으로 받는 "개발 연동 체험 상점"의 **API 개별 연동 키**(`test_ck_…`·`test_sk_…`)도 받는다. 화면은 클라이언트 키 접두사로 결제위젯(`gck`)·결제창(`ck`, `payment().requestPayment({method: "CARD"})`)을 고르고, `deploy.sh` 는 비밀 키가 같은 세트인지 본다. 라이브 키는 그대로 거절
  - EC2: `payment_gateway`·`toss_client_key` 는 Terraform 변수 → 사이트 설정. 비밀 키는 사람이 `put-parameter` 로 넣는 SecureString(`/<name>/ec2/toss-secret-key`, 4절의 SSM)이고 Terraform 은 이름과 읽기 권한만 갖는다(값이 state 에 남지 않게). `deploy.sh` 가 배포 때 복호화해 root 만 읽는 `secret.env` 로 payment-service 에만 넘긴다
  - EKS: 차트 `payment.gateway`·`payment.toss.clientKey`, 비밀 키는 손으로 만드는 Secret `toss-payments`(Alertmanager 웹훅과 같은 방식, Argo CD 가 관리하지 않음). Secret 이 없으면 payment-service Pod 가 뜨지 않는다
  - 토스 ↔ 가짜 PG 는 진행 중인 주문이 없을 때 바꾼다. PG 는 하나만 고르므로 토스로 승인된 주문의 취소·환불이 바꾼 뒤에는 가짜 PG 로 간다(운영 문서에 적음)
