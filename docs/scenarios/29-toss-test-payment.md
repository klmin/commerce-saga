# 시나리오 29. 토스 테스트 결제: 결제 대기 → 결제위젯 인증 → 승인 → 주문 완료, 완료 후 취소는 토스 취소로 환불 (후속 29)

[ADR 0043](../adr/0043-toss-payments-test-integration.md) 으로 주문 Saga 에 결제 대기(`AWAITING_PAYMENT`)를 두고, 사용자가 토스페이먼츠 결제위젯에서
인증하면 order-service 가 결제 인증(`POST /api/orders/{id}/payment`)을 받아 `Pay(paymentKey)` 를 보내고, payment-service 가 토스 승인 API 로 승인한다.
이 시나리오는 실제 운영 환경(EC2, `app.klmin.dev`)에서 토스 **테스트 키**로 한 번 끝까지 돌린 기록이다. 실제 돈은 나가지 않는다.

| | 확인하는 것 |
|---|---|
| 29a 결제 대기 시간 지남 | 주문 → 재고 예약 → 포인트(0P 라 건너뜀) → 결제 대기. 결제하지 않으면 10분 뒤 결제 취소 없이 역순 보상(재고 해제) → 주문 취소 |
| 29b 클라이언트 키 오류 | 사이트 설정의 클라이언트 키가 틀리면 결제위젯이 토스에서 401 로 뜨지 않고, 화면은 "결제창을 불러오지 못했습니다". 주문은 결제 대기 그대로 → 29a 로 정리 |
| 29c 결제 성공 | 결제위젯 → 토스 샌드박스 결제창 → 사용자 인증 → `successUrl` → 결제 인증 제출(202) → payment-service 가 토스 승인 → 주문 완료 |
| 29d 완료 후 취소 | 완료된 주문을 화면에서 취소 → 취소 건 → payment-service 가 토스 취소 API(`Idempotency-Key` = 주문 id) → 환불 완료 → 재고 반환 → 주문 취소 |

## 재현

- 키: 토스페이먼츠 개발자센터 → API 키 → **결제위젯 연동 키**의 테스트 키(`test_gck_`·`test_gsk_`). API 개별 연동 키(`test_ck_`·`test_sk_`)는 결제위젯에 쓸 수 없다.
  이번에는 토스 문서의 공용 테스트 키(`test_gck_docs_…`·`test_gsk_docs_…`)를 썼다. 공용 키의 결제는 토스의 공용 테스트 상점에 남아 **내 개발자센터의 API 로그·테스트 결제내역에는 보이지 않는다**(본인 상점 키로 바꾸면 보인다)
- EC2: 사이트 설정에 `PAYMENT_GATEWAY=toss`, `TOSS_CLIENT_KEY=test_gck_…`, `TOSS_SECRET_KEY_PARAM=<SecureString 이름>`, 비밀 키는 SecureString, 인스턴스 역할에 그 파라미터 `ssm:GetParameter` ([deploy/ec2/README.md](../../deploy/ec2/README.md)) → deploy-ec2
- 화면: `https://app.klmin.dev` 가입 → 상품 주문 → 결제위젯에서 결제수단 고르고 결제하기 → 카드사 앱·토스 앱 인증 → 완료 화면 → 주문 상세의 "주문 취소"
- 마지막 인증(카드사·토스 앱)은 사람이 해야 해서 자동화하지 않는다. 브라우저 e2e·스모크는 가짜 PG 그대로다(ADR 0043 43-3)
- 토스 쪽 상태를 직접 보려면 EC2 에서 비밀 키를 꺼내(출력하지 않고) 조회 API 를 부른다

```bash
sudo bash -c 'k=$(aws ssm get-parameter --region ap-northeast-1 --name /commerce-saga/ec2/toss-secret-key --with-decryption --query Parameter.Value --output text); curl -s -u "$k:" https://api.tosspayments.com/v1/payments/orders/<주문 id>'
```

## 결과

2026-12-22 EC2(`app.klmin.dev`, ADR 0042 42-2 로 Caddy 를 뺀 직후, 공용 테스트 키)에서 29a~29d 확인.

| | 결과 |
|---|---|
| 29a | 주문 3건(`01a29dbc…`·`01a29de1…`·`01a29de3…`) 모두 결제 대기 → 600초 뒤 `CANCELLED`, 실패 이유 `timeout: no payment in AWAITING_PAYMENT for 600s`. 결제를 부르지 않았으므로 결제 취소 없이 재고만 해제 |
| 29b | 사이트 설정의 클라이언트 키 끝에 문서에서 복사한 `.` 이 붙어 있었다. 배포는 통과했고, 결제위젯 요청이 토스에서 401 "인증되지 않은 시크릿 키 혹은 클라이언트 키" → 화면 "결제창을 불러오지 못했습니다". `.` 을 지우고 다시 배포하니 위젯이 떴다. 이 실수를 배포 때 거르도록 `deploy.sh` 가 클라이언트 키 형식도 검사한다(PR #287) |
| 29c | 결제위젯(퀵계좌이체·카드·토스페이·페이코·카카오페이·네이버페이) → "결제하기" → `payment-gateway-sandbox.tosspayments.com` 결제창 → 사용자가 휴대폰으로 인증 → 주문 `01a29dea…` **주문 완료** |
| 29d | 주문 `01a29dea…` 를 화면에서 취소 → 환불 완료 → 주문 취소, 결제 내역도 취소로 바뀜. payment-service 는 토스 취소 API 가 성공해야 환불 완료로 저장하므로 토스 쪽도 취소된 것 |

- 화면 흐름(가입·로그인·주문·결제위젯 표시·결제창 열기)은 헤드리스 브라우저로, 마지막 인증·취소는 사용자가 직접 했다
- 카드사를 고르면 실제 카드사 화면(예: KB국민카드 `kbcard.com`)이, 토스페이는 휴대폰 번호·QR 인증이 뜬다. 테스트 키라 승인돼도 돈은 나가지 않는다
- ADR 0043 의 "문서로 확인하지 못한 것" 두 가지(인증 뒤 승인하지 않은 주문 id 를 다시 결제창에 쓸 수 있는지, 같은 멱등 키에 다른 본문)는 이번에 확인하지 못했다. 본인 상점 키로 바꿀 때 다시 본다
