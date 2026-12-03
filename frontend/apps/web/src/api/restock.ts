import { z } from "zod";

import { api } from "@commerce/bff/api";
import type { ProductId } from "@/lib/products";

// 재입고 알림 신청 (notification-service, ADR 0026). 사용자는 로그인 세션(토큰의 sub)이고 내 신청만 다룬다

const subscription = z.object({ productId: z.uuid(), createdAt: z.string() });

export type RestockSubscription = z.infer<typeof subscription>;

/** 내 재입고 알림 신청 (최근 신청부터). 알림을 받았거나 취소한 신청은 빠진다 */
export async function myRestockSubscriptions(): Promise<RestockSubscription[]> {
  return z
    .array(subscription)
    .parse(await api<unknown>("/api/notifications/restock-subscriptions/me"));
}

/**
 * 재입고 알림 신청. 이미 신청했으면 그 신청(멱등). 이미 살 수 있는 상품이면 ApiError(409, reason ALREADY_IN_STOCK),
 * 신청이 100개면 ApiError(409, reason TOO_MANY)
 */
export async function subscribeRestock(productId: ProductId): Promise<RestockSubscription> {
  return subscription.parse(
    await api<unknown>("/api/notifications/restock-subscriptions", {
      method: "POST",
      body: JSON.stringify({ productId }),
    }),
  );
}

/** 재입고 알림 신청 취소 (없어도 된다) */
export async function cancelRestock(productId: ProductId): Promise<void> {
  await api<unknown>(`/api/notifications/restock-subscriptions/${encodeURIComponent(productId)}`, {
    method: "DELETE",
  });
}
