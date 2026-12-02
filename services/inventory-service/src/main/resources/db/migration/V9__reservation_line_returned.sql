-- 완료된 주문의 부분 취소(ADR 0024): 줄마다 어느 취소 건으로 돌려받았는지 남긴다. null 이면 아직 돌려받지 않은 줄.
-- 돌려받은 줄은 해제·확정·통째 반환에서 빠진다. 기존 행은 null (돌려받지 않음)
alter table stock_reservation_lines add column returned_cancellation_id uuid;
