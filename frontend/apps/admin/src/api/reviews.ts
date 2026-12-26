import { z } from "zod";

import { api } from "@commerce/bff/api";

// 리뷰 관리 (order-service /admin/reviews, ADR 0051)

export const REVIEWS_SIZE = 20;
export const MAX_REPLY_LENGTH = 1_000;

const page = z.object({
  items: z.array(
    z.object({
      id: z.string(),
      productId: z.string(),
      userId: z.string(),
      rating: z.number().int(),
      body: z.string(),
      updatedAt: z.string(),
      hidden: z.boolean(),
      reply: z.object({ body: z.string(), repliedAt: z.string() }).nullish(),
    }),
  ),
  hasNext: z.boolean(),
});

export type AdminReview = z.infer<typeof page>["items"][number];

/** 숨긴 것과 별점만 남긴 평가까지, 최근에 쓰거나 고친 순서 */
export async function reviewsPage(pageNo: number) {
  return page.parse(await api<unknown>(`/api/admin/reviews?page=${pageNo}&size=${REVIEWS_SIZE}`));
}

/** 숨기면 상품 화면의 목록과 평점에서 빠진다 */
export async function setReviewHidden(id: string, hidden: boolean): Promise<void> {
  await api<unknown>(`/api/admin/reviews/${encodeURIComponent(id)}/hidden`, {
    method: hidden ? "PUT" : "DELETE",
  });
}

/** 판매자 답글을 쓰거나 고친다 (ADR 0053) */
export async function saveReply(id: string, body: string): Promise<void> {
  await api<unknown>(`/api/admin/reviews/${encodeURIComponent(id)}/reply`, {
    method: "PUT",
    body: JSON.stringify({ body }),
  });
}

export async function deleteReply(id: string): Promise<void> {
  await api<unknown>(`/api/admin/reviews/${encodeURIComponent(id)}/reply`, { method: "DELETE" });
}
