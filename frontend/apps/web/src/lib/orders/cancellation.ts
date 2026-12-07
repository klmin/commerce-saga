// 완료된 주문의 상품별 취소·반품 (ADR 0024). 순수 함수라 화면과 테스트가 같이 쓴다.
// 규칙은 order-service Order.requestPartialCancel 과 같다: 완료된 주문만, 완료 후 기한(7일) 안, 한 번에 취소 건 하나,
// 줄 통째로, 환불은 현금 먼저(남은 결제 금액까지) 나머지는 포인트.
// 쿠폰을 쓴 주문은 줄마다 할인 몫이 있고(ADR 0028) 돌려받는 금액은 줄 금액 - 몫. 쿠폰은 마지막 줄까지 취소할 때 돌려받는다

type LineLike = {
  productId: string;
  quantity: number;
  unitPrice: number;
  cancelled?: boolean;
  discountShare?: number;
};

type CancellationLike = {
  status: string;
  refundAmount: number;
};

type OrderLike = {
  status: string;
  paidAmount: number;
  lines: LineLike[];
  cancelRequestedAt?: string | null;
  returnableUntil?: string | null;
  cancellations?: CancellationLike[];
};

/** 줄을 취소하면 돌려받는 금액: 줄 금액 - 쿠폰 할인 몫 */
export function refundableAmount(line: LineLike): number {
  return line.unitPrice * line.quantity - (line.discountShare ?? 0);
}

/** 아직 취소되지 않은 줄 */
export function remainingLines<L extends LineLike>(order: { lines: L[] }): L[] {
  return order.lines.filter((l) => !l.cancelled);
}

/** 환불·재고 반환이 진행 중인 취소 건이 있는가 */
export function hasCancellationInProgress(order: Pick<OrderLike, "cancellations">): boolean {
  return (order.cancellations ?? []).some((c) => c.status === "REQUESTED");
}

/** 완료 후 취소·반품 기한이 지났는가 (기한을 모르면 지나지 않은 것으로 본다: 서버가 다시 검사한다) */
export function isReturnWindowOver(order: Pick<OrderLike, "returnableUntil">, now: Date): boolean {
  return (
    Boolean(order.returnableUntil) && now.getTime() > Date.parse(order.returnableUntil as string)
  );
}

/**
 * 상품을 골라 취소·반품할 수 있는 주문: 완료됐고, 기한 안이고, 진행 중인 취소가 없고, 남은 상품이 있다.
 * 완료 전(진행 중)인 주문은 주문 전체 취소만 된다
 */
export function canReturnItems(order: OrderLike, now: Date): boolean {
  return (
    order.status === "COMPLETED" &&
    !order.cancelRequestedAt &&
    !isReturnWindowOver(order, now) &&
    !hasCancellationInProgress(order) &&
    remainingLines(order).length > 0
  );
}

/**
 * 고른 상품을 취소하면 돌려받는 현금·포인트 (서버와 같은 계산). 취소 금액 = 줄 금액 - 할인 몫의 합,
 * 현금 = min(취소 금액, 결제 금액 - 앞서 돌려준 현금),
 * 포인트 = 나머지. 실제 금액은 서버가 정해 취소 건에 남긴다
 */
export function refundPreview(
  order: OrderLike,
  productIds: readonly string[],
): { amount: number; cash: number; point: number } {
  const chosen = new Set(productIds);
  const amount = remainingLines(order)
    .filter((l) => chosen.has(l.productId))
    .reduce((sum, l) => sum + refundableAmount(l), 0);
  const cashRefunded = (order.cancellations ?? []).reduce((sum, c) => sum + c.refundAmount, 0);
  const cashLeft = Math.max(0, order.paidAmount - cashRefunded);
  const cash = Math.min(amount, cashLeft);
  return { amount, cash, point: amount - cash };
}
