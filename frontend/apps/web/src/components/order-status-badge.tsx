import { orderBadge } from "@/lib/orders/saga-view";

import { ToneBadge } from "./tone-badge";

/** 주문 상태 배지. 취소 요청(ADR 0020)·결제 대기(ADR 0043)를 진행 중과 나눠 보인다 */
export function OrderStatusBadge({
  status,
  cancelRequestedAt,
  awaitingPayment,
}: {
  status: string;
  cancelRequestedAt?: string | null;
  awaitingPayment?: boolean;
}) {
  return <ToneBadge {...orderBadge({ status, cancelRequestedAt, awaitingPayment })} />;
}
