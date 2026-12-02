-- 결제를 마지막으로 바꾼 처리의 trace 문맥(W3C traceparent). 결제 보정(PG 조회·늦은 승인 환불)이 이 문맥을 이어
-- 주문과 같은 trace 에 남는다 (ADR 0022). 없어도 되는 값이라 null 허용, 기존 행은 null 로 남는다
alter table payments add column traceparent varchar(55);
