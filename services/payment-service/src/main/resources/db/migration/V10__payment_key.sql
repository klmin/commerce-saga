-- 사용자의 결제 인증 키 (ADR 0043). 토스 PG 는 결과를 모를 때(UNKNOWN) 이 키로 조회한다.
-- 가짜 PG 시절 결제와 결제 전 취소는 null
alter table payments add column payment_key varchar(200);

-- 토스의 거래 id(= paymentKey)는 최대 200자
alter table payments alter column transaction_id type varchar(200);
