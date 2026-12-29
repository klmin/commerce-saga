# ADR 0028. 쿠폰: 새 참여 서비스 coupon-service 와 주문 Saga 의 쿠폰 사용 단계 (정액, 선착순 받기, 전체 취소만 복원)

- 상태: 채택 (2026-12-07, PR #187·#188·#200·#201, 시나리오 24). 주문 전 쿠폰 확인(쓸 수 없으면 바로 409)은 [ADR 0030](0030-order-coupon-precheck.md) 으로 보완
- 날짜: 2026-12-03

## 배경

주문 Saga 는 재고 예약 → 포인트 차감 → 결제 세 단계다(ADR 0003). 할인 수단은 포인트뿐이다. 쿠폰은 커머스에서 흔하고,
"정방향에 단계를 하나 넣으면 보상·취소·부분 취소·타임아웃이 모두 그 단계를 알아야 한다"를 보여 주기 좋다(AGENTS.md 분산 정합성
체크리스트 첫 항목).

사용자 결정(2026-12-03):

- 쿠폰은 **정액 할인만**(예: 3,000원, 최소 주문금액 조건). 정률은 하지 않는다
- **관리자가 수량 한정 쿠폰을 만들고, 사용자가 선착순으로 받는다**
- 쿠폰을 쓴 주문을 취소하면 **전체 취소일 때만 쿠폰을 돌려준다**. 부분 취소는 할인을 줄 금액 비율로 나눠 둔 몫만큼 덜 환불하고, 쿠폰은 그대로 둔다

지금 구조에서 확인한 것:

- `Order` 는 총액(줄 금액 합)과 사용 포인트(`pointAmount`)를 갖고, 결제 금액 = 총액 − 포인트다. 포인트가 0 이면 포인트 단계, 결제 금액이 0 이면 결제 단계를 건너뛴다
- 보상은 정방향의 역순(`CANCELLING_PAYMENT → REFUNDING_POINT → RELEASING_STOCK`), 단계마다 "그 단계를 했는지" 플래그(`pointUsed`)로 건너뛴다
- 완료 후 취소는 부분이든 전체든 취소 건 경로(ADR 0024)다: `PARTIAL_REFUNDING_PAYMENT → PARTIAL_REFUNDING_POINT → PARTIAL_RETURNING_STOCK → COMPLETED / CANCELLED`. 환불 금액은 현금 먼저, 남으면 포인트
- 서비스 간 조회는 읽기 모델이 먼저, 동기 조회는 ADR 로 남긴 예외만(AGENTS.md, ADR 0016)

## 결정

### 1. 쿠폰은 새 서비스 coupon-service 가 갖는다

- 쿠폰 정의·발급·사용 기록의 주인은 coupon-service(포트 8090, DB `coupon`)다. order·point 에 넣지 않는다
  - 쿠폰은 발급 수량·사용자별 보유·사용 상태라는 자기 규칙과 동시성(선착순)이 있다. 포인트와 성격이 달라(잔액이 아니라 낱개) point 에 넣으면 한 서비스가 두 모델을 갖는다
  - 새 참여 서비스를 붙이는 과정(토픽·DB·outbox 커넥터·Helm·CI) 자체가 이 저장소가 보여 주려는 것이다
- 토픽: `coupon.command`(order → coupon), `coupon.reply`(coupon → order). 이벤트 토픽은 두지 않는다(소비자가 없다)
- 패키지 `com.klmin.commerce.couponservice.coupon`, 헥사고날 구조, outbox·processed_message·멱등 기록 정리 스케줄러는 다른 참여 서비스와 같다

### 2. 모델

| 테이블 | 열 | 메모 |
|---|---|---|
| `coupons` (쿠폰 정의) | `id`(UUIDv7), `name`, `discount_amount`, `min_order_amount`, `total_quantity`, `issued_quantity`, `issue_starts_at`, `issue_ends_at`, `expires_at`, `created_at` | `issued_quantity <= total_quantity` CHECK. 만든 뒤 고치지 않는다(발급된 쿠폰의 의미가 바뀌지 않게) |
| `user_coupons` (발급된 쿠폰) | `id`(UUIDv7), `coupon_id`, `user_id`, `status`(`ISSUED`/`USED`), `used_order_id`, `issued_at`, `used_at` | `(coupon_id, user_id)` 유니크: 사람마다 한 장 |
| `coupon_usages` (주문별 사용 기록) | `order_id`(PK), `user_coupon_id`, `status`(`USED`/`REJECTED`/`RESTORED`), `reason`, 시각 | 같은 내용 재요청에 처음 결과를 다시 응답(ADR 0006), point 의 `point_usages` 와 같은 역할 |

- 할인액·최소 주문금액·유효 기간은 쿠폰 정의에 있다. 발급된 쿠폰은 정의를 id 로 참조한다(애그리거트 경계: 쿠폰 정의 / 발급된 쿠폰)
- 값 객체(`Money`·`UserId` 등)는 coupon-service 안에 따로 둔다(ADR 0015)

### 3. 선착순 받기: 조건부 UPDATE 한 줄 + 유니크

```sql
update coupons set issued_quantity = issued_quantity + 1
 where id = :id and issued_quantity < total_quantity and :now between issue_starts_at and issue_ends_at
```

- 먼저 이 사용자가 이미 받은 쿠폰(`(coupon_id, user_id)`)이 있는지 본다. 있으면 수량·기간과 상관없이 그 쿠폰을 200 으로 돌려준다(멱등: 마지막 한 장을 받은 응답을 잃고 다시 보내도, 발급 기간이 끝난 뒤 다시 보내도 같은 결과)
- 없으면 위 UPDATE. 1행이 바뀌면 같은 트랜잭션에서 `user_coupons` INSERT. 같은 사용자가 동시에 두 번 보내 `(coupon_id, user_id)` 유니크 위반이면 트랜잭션을 롤백하고(수량도 되돌아감) 이미 받은 쿠폰을 다시 읽어 200 으로 돌려준다
- 0행이고 받은 쿠폰도 없으면 소진(409 `soldOut`) 또는 발급 기간 아님(409 `notIssuable`). 행 락을 미리 잡지 않는다: UPDATE 가 행 락을 잡고 조건을 다시 보므로 수량을 넘지 않는다(ADR 0023 과 같은 방식)
- 인기 쿠폰 한 행에 몰리면 재고와 같은 행 락 대기가 생긴다(시나리오 18). 이 저장소 규모에서는 받아들이고, 시나리오에서 "N 장에 M 명이 동시에 → 정확히 N 장"만 증명한다. Redis 선점·버킷은 하지 않는다

### 4. 주문: 쿠폰과 할인액을 주문 요청에 싣고, 쿠폰 서비스가 Saga 단계에서 검증한다

- 주문 요청에 `userCouponId`, `couponDiscount`(화면이 계산한 할인액)를 더한다(없으면 쿠폰 없음). order 는 동기로 쿠폰을 조회하지 않는다
  - 가격은 주문 순간 실시간 값이 꼭 필요해 동기 조회했지만(ADR 0016), 쿠폰 할인액은 정액이라 화면 값이 틀릴 일이 드물고, 틀리면 Saga 단계에서 실패시키면 된다. 동기 의존(가용성 결합)을 하나 더 늘리지 않는다
- order 의 검사: `couponDiscount > 0`, 포인트 + 할인 <= 총액. 결제 금액 = 총액 − 할인 − 포인트
- 할인 배분: 주문을 만들 때 할인을 **줄 금액 비율로 나눠 줄마다 저장**한다(`order_lines.discount_share`). 줄마다 `floor(할인 × 줄 금액 / 총액)` 으로 내림하고, 남는 원(줄 수보다 적다)은 버린 소수 부분이 큰 줄부터(같으면 앞 줄) **한 줄에 1원씩** 더한다(최대 나머지 방식). 합은 정확히 할인액이고, 줄마다 `0 <= 할인 몫 <= 줄 금액` 이다(할인 < 총액이면 내림 값이 줄 금액보다 작아 1원을 더해도 넘지 않고, 할인 = 총액이면 나머지가 없다). 그래서 부분 취소 금액(줄 금액 − 몫)이 음수가 되지 않는다
- 멱등 요청 해시(`OrderRequestHash`)에 두 필드를 넣는다(같은 키·다른 쿠폰이면 422)

### 5. Saga: 재고 다음, 포인트 앞에 쿠폰 사용 단계

```
정방향: RESERVING_STOCK -> USING_COUPON -> USING_POINT -> PAYING -> COMPLETED
보상:   CANCELLING_PAYMENT -> REFUNDING_POINT -> RESTORING_COUPON -> RELEASING_STOCK -> CANCELLED
```

- 쿠폰이 없으면 `USING_COUPON` 을 건너뛴다(포인트·결제와 같은 방식). 쿠폰을 쓰지 않았으면(`couponUsed = false`) `RESTORING_COUPON` 을 건너뛴다
  - 예외: `USING_COUPON` 에서 **타임아웃으로 포기하면 응답을 못 받았어도 `RESTORING_COUPON` 을 지난다**(포인트 단계 타임아웃이 `pointUsed` 와 상관없이 환불하는 것과 같다). 사용은 커밋됐는데 `CouponUsed` 가 늦거나 사라진 경우 쿠폰이 USED 로 남지 않게 한다. 사용 기록이 없으면 복원이 RESTORED 를 먼저 남겨 뒤늦은 `UseCoupon` 도 막는다(6절)
- 재고 다음에 두는 이유: 가장 자주 실패하는 단계(품절)를 먼저 해서 쿠폰을 쓰고 돌려주는 일을 줄인다. 포인트 앞에 두는 이유: 할인이 확정된 뒤 포인트·결제 금액이 정해지는 순서가 화면 계산과 같다
- 진행 중 취소(ADR 0020)·타임아웃(정방향 단계는 포기 후 보상, 보상 단계는 끝까지 재전송)·늦은 응답 무시는 다른 단계와 같다
- `SagaState`·`OrderSaga.handle`·`onTimeout`·`currentCommand` 와 화면 상태 라벨에 새 상태를 넣는다

### 6. 메시지 (새 타입, ADR 0005)

| 커맨드 (coupon.command) | 응답 (coupon.reply) | coupon-service 처리 |
|---|---|---|
| `UseCoupon(orderId, userId, userCouponId, discountAmount, orderAmount)` | `CouponUsed(orderId)` / `CouponUseFailed(orderId, reason)` | 아래 검사를 모두 통과하면 `ISSUED → USED`(조건부 UPDATE `where status = 'ISSUED'`), `coupon_usages` USED. 하나라도 어긋나면 REJECTED 로 남기고 실패 응답 |
| `RestoreCoupon(orderId)` | `CouponRestored(orderId)` | 사용 기록이 USED 면 쿠폰을 `ISSUED` 로 되돌리고 기록 RESTORED. 기록이 없으면 RESTORED 로 남겨(뒤늦은 `UseCoupon` 은 실패 응답) 항상 같은 응답. 이미 RESTORED·REJECTED 면 그대로 응답 |

- `UseCoupon` 검사: 쿠폰 주인 = `userId`(남의 쿠폰 id 로 주문 불가, IDOR), 상태 `ISSUED`, 만료 전, 정의의 할인액 = `discountAmount`(화면 값과 다르면 실패), `orderAmount >= min_order_amount`
- 실패 사유는 `NOT_OWNER`·`ALREADY_USED`·`EXPIRED`·`DISCOUNT_MISMATCH`·`BELOW_MIN_ORDER_AMOUNT` 등 문자열(주문 취소 사유로 화면에 나간다)
- 같은 쿠폰을 두 주문이 동시에 쓰면 조건부 UPDATE 로 하나만 USED, 다른 쪽은 `ALREADY_USED` → 그 주문은 재고를 풀고 취소
- 같은 메시지 재전달은 `processed_message`, 같은 주문의 재요청은 `coupon_usages`(order_id PK)가 거른다(ADR 0006)
- 메시지 키는 orderId, 응답·커맨드 모두 outbox 로 낸다

### 7. 취소

- **진행 중 취소·Saga 실패**: 보상 단계 `RESTORING_COUPON` 으로 쿠폰을 돌려준다
- **완료 후 전체 취소**(남은 줄을 모두 취소하는 취소 건, ADR 0024): 부분 취소 단계에 쿠폰 복원을 더한다. 순서는 정방향의 역순

```
COMPLETED -> PARTIAL_REFUNDING_PAYMENT -> PARTIAL_REFUNDING_POINT -> PARTIAL_RESTORING_COUPON -> PARTIAL_RETURNING_STOCK -> CANCELLED
```

  - `PARTIAL_RESTORING_COUPON` 은 이 취소 건이 주문의 마지막 줄까지 취소하고, 쿠폰을 썼을 때만 지난다. 커맨드는 `RestoreCoupon(orderId)` 그대로다(주문 전체의 쿠폰을 돌려주는 의미가 같다, 주문당 한 번뿐이라 취소 건 id 가 필요 없다)
  - 여러 번 나눠 취소해 마지막 취소로 모든 줄이 취소돼도 마찬가지로 쿠폰을 돌려준다(결과가 전체 취소와 같다)
- **부분 취소**: 취소 금액 = 취소 줄의 (줄 금액 − 할인 몫) 합. 그다음은 ADR 0024 그대로 현금 먼저, 남으면 포인트. 모든 줄을 취소하면 환불 합 = 결제 금액 + 포인트(할인 몫 합 = 할인액)로 정확히 맞는다
  - 남은 줄 금액이 최소 주문금액 아래로 내려가도 할인을 회수하지 않는다(이미 나눈 몫만 뺀다)
- 돌려받은 쿠폰이 이미 만료됐으면 `ISSUED` 로 돌아가지만 쓸 수 없다(화면에 "만료"). 만료를 늘려 주지 않는다

### 8. API·권한·화면

- coupon-service (Gateway `/api/coupons/**`, `/api/admin/coupons/**`)
  - `GET /coupons`: 지금 받을 수 있는 쿠폰(발급 기간 안) + 남은 수량 + 내가 받았는지
  - `POST /coupons/{couponId}/claim`: 받기. 201(처음) / 200(이미 받음) / 409(`soldOut`, `notIssuable`) / 404
  - `GET /coupons/mine`: 내 쿠폰(상태·만료·사용 주문). 토큰 `sub` 로만 거른다
  - `POST /admin/coupons`(ADMIN): 쿠폰 만들기. 할인액 > 0, 수량 > 0, 기간 순서 검사(400). `GET /admin/coupons`: 목록과 발급·사용 수
- 사용자 화면: 쿠폰함(받을 수 있는 쿠폰 받기, 내 쿠폰), 주문 폼에서 쓸 수 있는 내 쿠폰 고르기(최소 주문금액·만료 걸러 할인액 표시, 결제 금액 = 총액 − 할인 − 포인트), 주문 상세에 할인액·줄 할인 몫, 타임라인 라벨
  - 2026-12-27 더함: 주문 폼에서 아직 받지 않은 쿠폰을 받아 바로 적용한다(지금 고른 것보다 많이 깎는 것만 권한다). 상품 상세에서도 받을 수 있는 쿠폰을 보이고, 로그인 전에는 이벤트로 보낸다. 받으면 화면 아래에 사용 기한과 쿠폰함 링크를 잠깐 보인다
  - 2026-12-29 바꿈: 상품 상세에서 받은 쿠폰은 사라지지 않고 "받음"으로 남는다(쿠폰함·이벤트와 같게). 다 나간 쿠폰만 뺀다
- 관리자 화면: 쿠폰 만들기·목록
- order 조회 응답에 `couponDiscount`, `userCouponId`, 줄마다 `discountShare` 를 더한다(필드 추가)

## 순서

| 단계 | 범위 |
|---|---|
| 16-0 | 이 ADR, PROGRESS 후속 표, README ADR 목록 |
| 16-1 | 계약(`UseCoupon` 등 6개, 토픽 상수). coupon-service: 쿠폰 정의·받기·내 쿠폰·관리자 API, 커맨드 처리(사용·복원), outbox·processed_message·정리 스케줄러. 서비스 등록(compose·DB·커넥터·Helm·EC2·CI 목록·Gateway 라우트). 단위·통합 테스트(선착순 동시 받기, 동시 사용, 복원 먼저 도착) |
| 16-2 | order: 요청 필드·할인 배분(V12), Saga 쿠폰 단계·보상·완료 후 취소 복원, 부분 취소 금액. 시나리오 24(쿠폰 주문 성공, 할인액 불일치 → 재고 해제·취소, 결제 실패 → 쿠폰 복원, 같은 쿠폰 두 주문 동시, 선착순 N 장, 부분 취소 → 나머지 취소로 복원) |
| 16-3 | 사용자 화면(쿠폰함·주문 폼·주문 상세), 관리자 화면(쿠폰), e2e |
| 16-4 | 마무리(PROGRESS·README, ADR 채택, 태그) |

## 결과

- 주문 Saga 가 네 단계가 되고, 보상·진행 중 취소·완료 후 취소가 모두 쿠폰을 역순으로 되돌린다
- 할인액은 화면 값을 믿고 받아 Saga 단계에서 확인한다. 틀리면 주문 접수 뒤에 취소로 끝난다(즉시 409 가 아님). 쿠폰 정의는 만든 뒤 바뀌지 않으므로 이 경우는 화면이 오래된 경우뿐이다
- 부분 취소는 할인 몫만큼 덜 환불되고 쿠폰은 돌아오지 않는다. 사용자에게 설명이 필요하다(주문 상세에 줄 할인 몫 표시)
- 서비스가 하나 늘어(10번째 백엔드 서비스) compose·k8s 자원과 CI 시간이 늘어난다
- 정률 쿠폰, 장바구니 쿠폰 여러 장, 상품·카테고리 한정 쿠폰, 가입 축하 쿠폰, 쿠폰 수정·회수는 하지 않는다
