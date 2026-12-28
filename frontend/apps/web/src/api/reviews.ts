import { z } from "zod";

import { api, publicApi } from "@commerce/bff/api";
import type { ProductId } from "@/lib/products";

// 평점·리뷰 (order-service, ADR 0051). 읽기는 로그인 없이, 쓰기는 그 상품을 산 회원만

export const MAX_BODY_LENGTH = 1_000;
export const REVIEWS_SIZE = 10;

const rating = z.object({
  productId: z.uuid(),
  average: z.number(),
  /** 평가 수 (별점만 남긴 것 포함) */
  ratings: z.number().int(),
  /** 글이 있는 평가 수 */
  reviews: z.number().int(),
  /** 1점부터 5점까지의 평가 수 */
  counts: z.array(z.number().int()).length(5),
});

const productReviews = z.object({
  rating,
  items: z.array(
    z.object({
      id: z.uuid(),
      userId: z.uuid(),
      rating: z.number().int(),
      body: z.string(),
      createdAt: z.string(),
      edited: z.boolean(),
      /** "도움돼요"를 누른 회원 수 (ADR 0052). 배포 중 옛 서버의 응답에는 없다 */
      helpful: z.number().int().default(0),
      /** 판매자 답글 (ADR 0053) */
      reply: z.object({ body: z.string(), repliedAt: z.string() }).nullish(),
    }),
  ),
  hasNext: z.boolean(),
  /** 최신순에서 다음 쪽이 있을 때만 (ADR 0061) */
  nextCursor: z.string().nullish(),
});

const review = z.object({ rating: z.number().int(), body: z.string(), hidden: z.boolean() });

const myReviewState = z.object({ canWrite: z.boolean(), review: review.nullable() });

export type Rating = z.infer<typeof rating>;
/** 리뷰 순서. 같으면 최신순 */
export type ReviewSort = "latest" | "helpful";
export type ReviewsPage = z.infer<typeof productReviews>;
export type ProductReview = ReviewsPage["items"][number];
export type MyReview = z.infer<typeof review>;

/** 상품 목록에 붙일 평점 (50개까지). 평가가 없는 상품은 빠진다 */
export async function ratingsOf(productIds: readonly ProductId[]): Promise<Rating[]> {
  return z
    .array(rating)
    .parse(await publicApi<unknown>(`/api/reviews/ratings?productIds=${productIds.join(",")}`));
}

/** 이어 읽을 자리. 최신순은 앞 응답의 nextCursor, 도움순은 몇 번째 쪽인지 */
export type ReviewsFrom = { cursor: string } | { page: number };
export const FIRST_REVIEWS: ReviewsFrom = { page: 0 };

export async function reviewsOf(productId: ProductId, sort: ReviewSort, from: ReviewsFrom) {
  const start =
    "cursor" in from ? `cursor=${encodeURIComponent(from.cursor)}` : `page=${from.page}`;
  return productReviews.parse(
    await publicApi<unknown>(
      `/api/reviews?productId=${encodeURIComponent(productId)}&sort=${sort}&${start}&size=${REVIEWS_SIZE}`,
    ),
  );
}

const mine = (productId: ProductId) => `/api/reviews/me/${encodeURIComponent(productId)}`;

/** 내 리뷰와 지금 쓰거나 고칠 수 있는지 */
export async function myReview(productId: ProductId) {
  return myReviewState.parse(await api<unknown>(mine(productId)));
}

/** 새로 쓰거나 고친다. 산 적이 없으면 ApiError(422), 관리자가 숨긴 리뷰면 ApiError(409) */
export async function writeReview(
  productId: ProductId,
  content: { rating: number; body: string },
): Promise<void> {
  await api<unknown>(mine(productId), { method: "PUT", body: JSON.stringify(content) });
}

export async function deleteReview(productId: ProductId): Promise<void> {
  await api<unknown>(mine(productId), { method: "DELETE" });
}

/** 이 상품의 리뷰 가운데 내가 "도움돼요"를 누른 것 */
export async function myHelpfuls(productId: ProductId): Promise<string[]> {
  return z
    .object({ reviewIds: z.array(z.uuid()) })
    .parse(await api<unknown>(`${mine(productId)}/helpful`)).reviewIds;
}

/** 도움돼요 누르기·취소. 여러 번 보내도 결과가 같다 */
export async function setHelpful(reviewId: string, helpful: boolean): Promise<void> {
  await api<unknown>(`/api/reviews/${encodeURIComponent(reviewId)}/helpful`, {
    method: helpful ? "PUT" : "DELETE",
  });
}

/** 회원 id → 닉네임 (auth-service). 없는 회원은 빠진다 */
export async function nicknames(userIds: readonly string[]): Promise<Record<string, string>> {
  return z
    .record(z.string(), z.string())
    .parse(await publicApi<unknown>(`/api/users/nicknames?ids=${userIds.join(",")}`));
}
