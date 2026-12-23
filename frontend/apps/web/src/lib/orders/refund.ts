import type { Tone } from "@/lib/history/labels";

// 환불 상태 (ADR 0045). 주문·취소 건의 "완료"는 되돌리기(재고·포인트)가 끝났다는 뜻이고, 돈이 돌아갔는지는 이 상태가 말한다

type RefundLike = { cancellationId?: string | null; status: string };
type OrderLike<R extends RefundLike> = { refunds?: R[] };

export type RefundView = { label: string; tone: Tone; note?: string };

const REFUND_STATUS: Record<string, RefundView> = {
  PENDING: { label: "환불 처리 중", tone: "progress" },
  REFUNDED: {
    label: "환불 완료",
    tone: "success",
    note: "카드사에 따라 영업일 3~7일 뒤 반영됩니다.",
  },
  FAILED: {
    label: "환불 지연",
    tone: "danger",
    note: "환불이 지연되고 있어요. 확인 후 처리해 드릴게요.",
  },
};

export function refundView(status: string): RefundView {
  return REFUND_STATUS[status] ?? { label: "환불 처리 중", tone: "progress" };
}

/** 결과를 기다리는 환불이 있는가. 지연(FAILED)은 사람이 처리하므로 기다리지 않는다 */
export function isRefunding(order: OrderLike<RefundLike>): boolean {
  return (order.refunds ?? []).some((r) => r.status === "PENDING");
}

// 환불 소식을 기다려 주는 시간. 이 기능 전에 취소한 주문은 소식이 영영 없으므로 끝없이 기다리지 않는다
const REFUND_NEWS_WAIT_MS = 30_000;

/**
 * 되돌리기는 끝났는데 환불 소식(payment.events)이 아직 오지 않았는가. 소식은 되돌리기와 따로 와서 조금 늦을 수 있다.
 * 돌려줄 현금이 있는 방금 끝난 취소만 기다린다
 */
export function awaitingRefundNews(
  order: OrderLike<RefundLike> & {
    status: string;
    updatedAt: string;
    cancellations?: {
      status: string;
      refundAmount: number;
      refundStatus?: string | null;
      completedAt?: string | null;
    }[];
  },
  history: { event: string }[],
  now: number,
): boolean {
  const recent = (at?: string | null) => !!at && now - Date.parse(at) < REFUND_NEWS_WAIT_MS;
  const happened = (event: string) => history.some((h) => h.event === event);
  // 결제 중 취소: 승인된 결제를 통째로 돌려준다
  const whole =
    order.status === "CANCELLED" &&
    happened("PAYMENT_APPROVED") &&
    happened("PAYMENT_CANCELLED") &&
    !wholeRefund(order) &&
    recent(order.updatedAt);
  return (
    whole ||
    (order.cancellations ?? []).some(
      (c) =>
        c.status === "COMPLETED" && c.refundAmount > 0 && !c.refundStatus && recent(c.completedAt),
    )
  );
}

/** 주문 전체 환불. 상품별 취소·반품의 환불은 취소 건에 붙어 있다 */
export function wholeRefund<R extends RefundLike>(order: OrderLike<R>): R | undefined {
  return order.refunds?.find((r) => !r.cancellationId);
}

/** 취소 건의 상태 문구. 되돌리는 중이면 "처리 중", 끝났으면 환불 상태(돌려줄 현금이 없거나 모르면 "완료") */
export function cancellationView(cancellation: {
  status: string;
  refundStatus?: string | null;
}): RefundView {
  if (cancellation.status !== "COMPLETED") {
    return { label: "처리 중", tone: "progress" };
  }
  return cancellation.refundStatus
    ? refundView(cancellation.refundStatus)
    : { label: "완료", tone: "success" };
}
