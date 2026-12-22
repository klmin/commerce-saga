-- 결제 인증 대기 (ADR 0043). 상태 AWAITING_PAYMENT 는 기존 varchar(30) 에 들어가므로 DDL 이 없다

-- 사용자가 결제창에서 인증한 결제의 키. 받기 전이거나 결제가 없는 주문이면 null.
-- 결제 단계의 Pay 재전송과, 같은 결제 인증의 재요청(새로고침)인지 가리는 데 쓴다
alter table order_sagas add column payment_key varchar(200);

-- 결제 인증 대기를 벗어난 시각(결제 인증을 받음·시간 지남·사용자 취소). 멈춘 Saga 지표(commerce.saga.oldest.active.age)는
-- 그 뒤의 단계(결제·보상)를 이때부터 잰다. 사용자가 결제창에 머문 시간을 멈춘 것으로 세지 않는다
alter table order_sagas add column awaiting_payment_ended_at timestamptz;
