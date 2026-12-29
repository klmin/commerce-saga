# 시나리오 36. 판매순: 완료된 주문 → 최근 판매 수량 → sales.events → 검색 정렬

상품 목록의 판매순은 최근 30일에 완료된 주문의 수량을 쓴다([ADR 0064](../adr/0064-sales-sort.md)). order-service 와 search-service 의 테스트는 각자 자기 쪽만 보므로, 여기서는 주문부터 검색까지 한 번에 확인한다.

```
주문 완료 → order-service 가 주기마다 다시 셈(product_sales) → outbox → sales.events → search-service → sort=sales
```

## 재현

인프라와 서비스를 띄우고 커넥터를 등록한 뒤 실행한다. order-service 는 세는 주기를 짧게 띄운다.

```bash
ORDER_PRODUCT_SALES_INTERVAL=5s ./gradlew :services:order-service:bootRun
bash scripts/register-connectors.sh
bash scripts/smoke-sales-sort.sh
```

기본 주기(5분) 그대로면 `TIMEOUT_SECONDS=400 bash scripts/smoke-sales-sort.sh`.

## 확인하는 것 (`scripts/smoke-sales-sort.sh`, CI e2e 두 relay 모드)

시드 1~3(키보드·마우스·허브) 중 지금 판매순에서 가장 뒤인 상품을 쓴다. 앞에서 돈 시나리오가 판 수량이 있어도 되고, 끝나면 주문을 취소해 재고가 돌아온다.

| | 기대 |
|---|---|
| 36a 주문 완료 | 40개를 사서 완료하면 판매순 맨 앞으로 온다 |
| 36b 옛 이벤트 | 토픽에 version 1, 수량 0 인 옛 이벤트를 직접 넣어도 맨 앞 그대로다 |
| 36c 취소 | 그 주문을 취소하면 맨 앞에서 내려간다 |

## 결과 (2026-12-29, 로컬 Debezium 모드, 주기 5초)

```
== 36a. 상품 3 을 40개 사서 완료 → 판매순 맨 앞
  ok  주문 완료 5초 뒤 맨 앞
== 36b. 늦게 온 옛 이벤트는 무시
  ok  옛 이벤트(version 1, 수량 0) 무시, 맨 앞 유지
== 36c. 주문 취소 → 판매 수량에서 빠짐
  ok  취소 4초 뒤 맨 앞에서 내려감
시나리오 36 통과
```
