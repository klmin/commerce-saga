import { z } from "zod";

import { api, apiIfSignedIn } from "@commerce/bff/api";

const payment = z.object({
  paymentId: z.string(),
  orderId: z.string(),
  amount: z.number().int(),
  // APPROVED·DECLINED·UNKNOWN·CANCELLED·REFUNDED·REFUND_FAILED
  status: z.string(),
  reason: z.string().nullable(),
  createdAt: z.string(),
  updatedAt: z.string(),
});

export type Payment = z.infer<typeof payment>;

export const PAYMENTS_PAGE_SIZE = 20;

/** 내 결제 (최신순). 다음 쪽은 마지막 paymentId 를 before 로 */
export async function myPayments(before?: string): Promise<Payment[]> {
  const params = new URLSearchParams({ size: String(PAYMENTS_PAGE_SIZE) });
  if (before) {
    params.set("before", before);
  }
  return z.array(payment).parse(await api<unknown>(`/api/payments?${params}`));
}

const notification = z.object({
  // 알림 id: UUIDv7 문자열 (ADR 0018)
  id: z.string(),
  // 주문 알림의 주문. 재입고 알림(ADR 0026)은 없음
  orderId: z
    .string()
    .nullish()
    .transform((v) => v ?? undefined),
  // 재입고 알림의 상품 (화면이 이름·상세 링크를 붙인다). 주문 알림은 없음
  productId: z
    .string()
    .nullish()
    .transform((v) => v ?? undefined),
  // OrderCompleted·OrderCancelled·OrderPartiallyCancelled (order.events), RestockAvailable (inventory.events, ADR 0026)
  type: z.string(),
  message: z.string(),
  createdAt: z.string(),
  // 읽은 시각. null 이면 안 읽음, 없으면(배포 중인 옛 서버) 모름
  readAt: z.string().nullish(),
});

export type Notification = z.infer<typeof notification>;

export const NOTIFICATIONS_PAGE_SIZE = 20;

/** 내 알림 (최신순). 다음 쪽은 마지막 id(UUIDv7, id 순 = 시간 순)를 before 로 */
export async function myNotifications(
  before?: string,
  size = NOTIFICATIONS_PAGE_SIZE,
): Promise<Notification[]> {
  const params = new URLSearchParams({ size: String(size) });
  if (before) {
    params.set("before", before);
  }
  return z.array(notification).parse(await api<unknown>(`/api/notifications/me?${params}`));
}

/** 안 읽은 알림 개수. 뒤에서 저절로 다시 읽으므로, 세션이 끝났어도 보던 화면을 로그인으로 넘기지 않고 0 으로 본다 */
export async function unreadNotificationCount(): Promise<number> {
  const body = await apiIfSignedIn<unknown>("/api/notifications/me/unread-count");
  return body === null ? 0 : z.object({ count: z.number().int() }).parse(body).count;
}

/** 알림 하나를 읽음으로 (이미 읽었어도 된다) */
export async function readNotification(id: string): Promise<void> {
  await api<unknown>(`/api/notifications/${encodeURIComponent(id)}/read`, { method: "PUT" });
}

/** 모두 읽음. 화면에 보인 가장 최근 알림까지만이라, 그사이 새로 온 알림은 안 읽음으로 남는다 */
export async function readAllNotifications(lastId: string): Promise<void> {
  await api<unknown>(`/api/notifications/me/read?${new URLSearchParams({ lastId })}`, {
    method: "PUT",
  });
}
