import { z } from "zod";

import { api } from "@commerce/bff/api";

const line = z.object({
  productId: z.uuid(),
  quantity: z.number().int(),
  unitPrice: z.number().int(),
  // 완료된 주문의 취소·반품으로 취소된 줄 (ADR 0024). 옛 응답에는 없다
  cancelled: z.boolean().optional(),
  cancellationId: z.string().nullish(),
  // 주문 쿠폰 할인 중 이 줄의 몫 (ADR 0028). 취소·반품 환불은 줄 금액 - 몫. 옛 응답·목록에는 없다
  discountShare: z.number().int().optional(),
});

// 취소 건: 완료된 주문에서 상품을 골라 한 번 취소·반품한 것 (ADR 0024). REQUESTED 면 환불·재고 반환 진행 중
const cancellation = z.object({
  cancellationId: z.string(),
  productIds: z.array(z.string()),
  refundAmount: z.number().int(),
  refundPoint: z.number().int(),
  reason: z.string().nullable(),
  status: z.enum(["REQUESTED", "COMPLETED"]),
  createdAt: z.string(),
  completedAt: z.string().nullable(),
  // 이 취소 건의 현금 환불 상태 (ADR 0045). 돌려줄 현금이 없거나 옛 취소면 없다
  refundStatus: z.string().nullish(),
});

// 환불 (ADR 0045): PENDING·REFUNDED·FAILED. cancellationId 가 없으면 주문 전체 환불
const refund = z.object({
  cancellationId: z.string().nullish(),
  amount: z.number().int(),
  status: z.string(),
  updatedAt: z.string(),
});

const orderStatus = z.enum(["PENDING", "COMPLETED", "CANCELLED"]);

const order = z.object({
  orderId: z.string(),
  status: orderStatus,
  totalAmount: z.number().int(),
  pointAmount: z.number().int(),
  // 쿠폰 할인 (ADR 0028). 결제 금액 = 주문 금액 - 할인 - 포인트. 옛 응답에는 없다
  couponDiscount: z.number().int().optional(),
  userCouponId: z.string().nullish(),
  paidAmount: z.number().int(),
  cancelReason: z.string().nullable(),
  lines: z.array(line),
  createdAt: z.string(),
  updatedAt: z.string(),
  // 사용자가 취소를 요청한 시각 (ADR 0020). 진행 중이면 "취소 요청됨". 옛 응답에는 없다
  cancelRequestedAt: z.string().nullish(),
  // 완료 시각과 취소·반품을 받는 마지막 시각 (ADR 0024, 완료 후 7일). 완료 전이거나 목록 응답이면 없다
  completedAt: z.string().nullish(),
  returnableUntil: z.string().nullish(),
  cancellations: z.array(cancellation).optional(),
  // 목록 응답·옛 응답에는 없다
  refunds: z.array(refund).optional(),
  // 결제를 기다리는 중 (ADR 0043). 목록 응답에만 있다: 상세는 Saga 상태로 안다
  awaitingPayment: z.boolean().optional(),
});

const sagaStep = z.object({
  event: z.string(),
  state: z.string(),
  reason: z.string().nullable(),
  occurredAt: z.string(),
});

const saga = z.object({
  orderId: z.string(),
  state: z.string(),
  finished: z.boolean(),
  compensating: z.boolean(),
  pointUsed: z.boolean(),
  failureReason: z.string().nullable(),
  history: z.array(sagaStep),
  // 이때까지 결제하지 않으면 자동으로 취소된다 (ADR 0043). 결제 대기가 아니거나 옛 응답이면 없다
  paymentDueAt: z.string().nullish(),
});

export type Order = z.infer<typeof order>;
export type OrderLine = z.infer<typeof line>;
export type OrderCancellation = z.infer<typeof cancellation>;
export type OrderRefund = z.infer<typeof refund>;
export type OrderSaga = z.infer<typeof saga>;

export type PlaceOrderInput = {
  lines: Pick<OrderLine, "productId" | "quantity" | "unitPrice">[];
  pointAmount: number;
  /** 쓸 쿠폰(받은 쿠폰 id)과 화면이 계산한 할인액. 둘 다 있거나 둘 다 없다. 다르면 쿠폰 단계에서 실패한다 (ADR 0028) */
  userCouponId?: string;
  couponDiscount?: number;
  /** 장바구니 주문이면 true: 주문한 상품이 장바구니에서 빠진다 (주문과 같은 트랜잭션) */
  fromCart?: boolean;
};

export const ORDERS_PAGE_SIZE = 20;

/**
 * 주문 생성. 응답 시점에는 PENDING 이고 Saga 는 비동기로 진행된다.
 * 같은 idempotencyKey 로 다시 보내면 새로 만들지 않고 처음 주문을 돌려준다(시나리오 10). 같은 키에 내용이 다르면 ApiError(422)
 */
export async function placeOrder(input: PlaceOrderInput, idempotencyKey: string): Promise<Order> {
  return order.parse(
    await api<unknown>("/api/orders", {
      method: "POST",
      headers: { "Idempotency-Key": idempotencyKey },
      body: JSON.stringify(input),
    }),
  );
}

/** 내 주문 (최신순). 다음 쪽은 마지막 orderId 를 before 로 */
export async function myOrders(before?: string): Promise<Order[]> {
  const params = new URLSearchParams({ size: String(ORDERS_PAGE_SIZE) });
  if (before) {
    params.set("before", before);
  }
  return z.array(order).parse(await api<unknown>(`/api/orders?${params}`));
}

/** 남의 주문이거나 없으면 ApiError(404) */
export async function getOrder(orderId: string): Promise<Order> {
  return order.parse(await api<unknown>(`/api/orders/${encodeURIComponent(orderId)}`));
}

/**
 * 주문 취소 (ADR 0020). 진행 중이면 다음 단계 응답에서 되돌리고, 완료됐으면 남은 상품 전부를 취소·반품한다(ADR 0024, 기한 안).
 * 결과는 주문·Saga 를 다시 읽어 본다.
 * 여러 번 보내도 한 번만 반영된다. 남의 주문이거나 없으면 ApiError(404)
 */
export async function cancelOrder(orderId: string): Promise<Order> {
  return order.parse(
    await api<unknown>(`/api/orders/${encodeURIComponent(orderId)}/cancel`, { method: "POST" }),
  );
}

/**
 * 완료된 주문의 상품을 골라 취소·반품 (ADR 0024). 접수되면 환불(현금 먼저, 남으면 포인트)·재고 반환이 이어진다.
 * 같은 상품으로 다시 보내면 진행 중인 취소 건을 그대로 돌려준다.
 * 409(기한 지남·이미 취소됨·다른 취소 진행 중), 400(잘못된 상품), 404(남의 주문)는 ApiError
 */
export async function requestCancellation(
  orderId: string,
  productIds: string[],
): Promise<{ cancellationId: string; order: Order }> {
  return z.object({ cancellationId: z.string(), order }).parse(
    await api<unknown>(`/api/orders/${encodeURIComponent(orderId)}/cancellations`, {
      method: "POST",
      body: JSON.stringify({ productIds }),
    }),
  );
}

const paymentSubmission = z.object({
  paymentKey: z.string().trim().min(1).max(200),
  amount: z.number().int().nonnegative(),
});

export type PaymentSubmission = z.infer<typeof paymentSubmission>;

/** 결제 인증 제출을 거절한 이유 (409 Problem Details 의 code, ADR 0043) */
export type PaymentRejection = "NOT_AWAITING_PAYMENT" | "PAYMENT_KEY_MISMATCH" | "AMOUNT_MISMATCH";

/**
 * 결제 인증 결과를 주문에 낸다 (ADR 0043). 주문이 결제 대기(AWAITING_PAYMENT)일 때만 받고, 금액은 주문의 결제 금액과 같아야 한다.
 * 접수되면(202) Saga 가 결제를 시작한다. 같은 paymentKey 로 다시 보내면 200(이미 접수됨). 결과는 주문·Saga 를 다시 읽어 본다.
 * 409(결제 대기가 아님·다른 결제가 이미 접수됨·금액이 다름, problem.code), 404(남의 주문)는 ApiError
 */
export async function submitPayment(orderId: string, input: PaymentSubmission): Promise<void> {
  await api<unknown>(`/api/orders/${encodeURIComponent(orderId)}/payment`, {
    method: "POST",
    body: JSON.stringify(paymentSubmission.parse(input)),
  });
}

export async function getOrderSaga(orderId: string): Promise<OrderSaga> {
  return saga.parse(await api<unknown>(`/api/orders/${encodeURIComponent(orderId)}/saga`));
}
