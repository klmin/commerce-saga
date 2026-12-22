# 시나리오 24. 쿠폰 사용 단계: 재고 → 쿠폰 → 포인트 → 결제, 보상·완료 후 전체 취소에서 쿠폰 복원

주문 Saga 에 쿠폰 사용 단계를 넣었다([ADR 0028](../adr/0028-coupon-saga-step.md)). 정방향에 단계가 하나 늘면 보상·타임아웃·진행 중 취소·완료 후 취소가 모두 그 단계를 알아야 한다. 이 시나리오는 그 경로들을 실제 서비스로 확인한다.

## 구성

| | |
|---|---|
| 주문 | 요청에 `userCouponId`·`couponDiscount`(화면이 계산한 할인액). order 는 쿠폰을 동기로 조회하지 않는다. 검사는 할인 > 0 과 쿠폰 id 를 함께, 포인트 + 할인 <= 총액. 결제 금액 = 총액 − 할인 − 포인트 |
| 할인 배분 | 주문을 만들 때 줄 금액 비율로 나눠 줄마다 `discount_share` 에 저장(V12). 내림한 뒤 남는 원은 버린 나머지가 큰 줄부터 1원씩(같으면 앞 줄). 합 = 할인액, 줄마다 0 이상 줄 금액 이하 |
| Saga | `RESERVING_STOCK → USING_COUPON → USING_POINT → AWAITING_PAYMENT → PAYING`(결제 대기는 ADR 0043). 쿠폰이 없으면 쿠폰 단계를 건너뛴다. 보상은 `CANCELLING_PAYMENT → REFUNDING_POINT → RESTORING_COUPON → RELEASING_STOCK`(쓴 쿠폰만 복원). 쿠폰 단계를 타임아웃으로 포기하면 응답이 없어도 `RESTORING_COUPON` 을 지난다(사용은 커밋됐는데 응답만 늦었을 수 있다) |
| 완료 후 취소 | 부분 취소는 (줄 금액 − 할인 몫) 을 현금 먼저 돌려주고 쿠폰은 그대로. 마지막 줄까지 취소하는 취소 건만 `PARTIAL_REFUNDING_POINT` 다음 `PARTIAL_RESTORING_COUPON` 을 지난다. `CouponRestored` 에는 취소 건 id 가 없다(주문당 한 번) |
| 메시지 | `coupon.command`(`UseCoupon`, `RestoreCoupon`) → `coupon.reply`(`CouponUsed`, `CouponUseFailed`, `CouponRestored`). 키 = orderId. `OrderCompleted` 에 `couponDiscount` 추가(필드 추가, 옛 메시지는 0) |

## 재현

```bash
docker compose -f infra/docker-compose.yml up -d --wait
# auth·product·inventory·point·payment·coupon·order-service, gateway 기동 뒤
bash scripts/smoke-coupon.sh
```

## 확인하는 것 (`scripts/smoke-coupon.sh`, CI e2e 두 relay 모드·k8s kind)

실행마다 관리자가 새 쿠폰을 만든다(이름에 시각).

| | 기대 |
|---|---|
| 24a 성공 | 3,000원 쿠폰(최소 20,000원)을 받아 마우스 25,000원 + 포인트 1,000 으로 주문 → COMPLETED. 결제 21,000, Saga 단계 `RESERVING_STOCK USING_COUPON USING_POINT PAYING COMPLETED`, 내 쿠폰 USED·사용 주문 = 이 주문 |
| 24b 할인액 불일치 | 할인 2,500 으로 주문(쿠폰은 3,000) → 주문 전 쿠폰 확인에서 바로 409(`couponRejection` = `DISCOUNT_MISMATCH`, [ADR 0030](../adr/0030-order-coupon-precheck.md)), 주문 없음. 쿠폰 ISSUED 그대로, 재고·포인트 그대로. (후속 18 전에는 접수 뒤 쿠폰 단계 실패 → 재고 해제 → CANCELLED 였다. 확인을 건너뛴 주문은 지금도 그 경로이고 order-service Saga 테스트가 본다) |
| 24c 결제 실패 | PG 거절 → `REFUNDING_POINT → RESTORING_COUPON → RELEASING_STOCK`. 쿠폰 다시 ISSUED, 포인트·재고 원복. 돌려받은 쿠폰으로 다시 주문하면 완료 |
| 24d 같은 쿠폰 동시 | 같은 쿠폰으로 주문 둘을 동시에 → 하나 COMPLETED(쿠폰의 사용 주문), 다른 하나는 CANCELLED(`ALREADY_USED`) 또는 (앞 주문의 쿠폰 단계가 먼저 끝났으면) 주문 전 확인에서 409(`ALREADY_USED`). 가용 재고는 완료된 주문만큼만 줄어듦 |
| 24e 선착순 | 3장짜리 쿠폰에 5명이 동시에 받기 → 201 셋, 409(`soldOut`) 둘, 관리자 목록의 발급 수 3 |
| 24f 부분 → 나머지 취소 | 허브 18,000 + 마우스 25,000, 할인 5,000(몫 2,093 / 2,907), 포인트 2,000, 결제 36,000. 허브 줄 취소 → 15,907 현금 환불, 쿠폰 USED 그대로. 나머지 취소 → 남은 현금·포인트 환불 + 쿠폰 ISSUED. 현금 환불 합 = 결제 금액, 포인트 원복, 마지막 취소 단계에 `PARTIAL_RESTORING_COUPON` |

자동 테스트(이 PR): 도메인 단위로 할인 배분(나누어떨어짐, 남는 원의 순서, 할인 = 총액, long 을 넘는 곱), 잘못된 입력 400, 부분 취소 금액. Saga 단위로 정방향·건너뛰기·쿠폰 실패·결제 실패 보상 순서·진행 중 취소·쿠폰 단계 타임아웃(재전송 → 포기 → 복원, 늦은 `CouponUsed` 무시)·포인트·결제 단계 포기 후 쿠폰 복원·마지막 취소 건의 복원(취소 건 id 없는 응답)·부분 취소는 복원하지 않음. Testcontainers 로 할인 몫·쿠폰 사용 여부의 저장·조회, `UseCoupon` 에 실리는 값, 목록의 결제 금액, 부분 취소 → 나머지 취소의 쿠폰 복원, 쿠폰 실패 → 재고 해제.

coupon-service 쪽(받기 동시성, 같은 쿠폰 동시 사용, 복원이 사용보다 먼저 도착)은 16-1(PR #188)의 통합 테스트가 본다.

## 결과

PR #200 CI(e2e 두 relay 모드 scheduler·debezium, k8s kind)에서 24a~24f 모두 통과. 처음 실행에서 24e 가 실패했는데 원인은 스크립트였다: 동시에 받은 응답을 파일마다 줄바꿈 없이 써서 이으면 상태 코드가 붙었다(`409201201201409`). 서버 쪽 결과(201 셋·409 둘·발급 수 3)는 맞았다.

화면(16-3): 사용자 쿠폰함(받기·내 쿠폰), 주문 폼의 쿠폰 선택(최소 주문 금액·만료로 거름), 주문 상세의 할인·줄별 할인 몫·쿠폰 단계, 관리자 쿠폰 만들기·발급 현황. 브라우저 e2e(`frontend/apps/admin/e2e/coupons.spec.ts`)가 관리자가 만든 쿠폰을 새 사용자가 받아 주문(쿠폰 단계 포함 5단계 완료) → 주문 취소로 쿠폰 복원까지 본다.
