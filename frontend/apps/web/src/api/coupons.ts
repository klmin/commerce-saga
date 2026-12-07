import { z } from "zod";

import { api } from "@commerce/bff/api";

// 쿠폰 (coupon-service, Gateway /api/coupons/**, ADR 0028). 사용자는 세션의 토큰으로만 정해진다

const claimable = z.object({
  id: z.uuid(),
  name: z.string(),
  discountAmount: z.number().int(),
  minOrderAmount: z.number().int(),
  remainingQuantity: z.number().int(),
  issueEndsAt: z.string(),
  expiresAt: z.string(),
  claimed: z.boolean(),
});

const myCoupon = z.object({
  /** 받은 쿠폰 id (주문에 보내는 userCouponId) */
  id: z.uuid(),
  couponId: z.uuid(),
  name: z.string(),
  discountAmount: z.number().int(),
  minOrderAmount: z.number().int(),
  expiresAt: z.string(),
  // ISSUED(쓸 수 있음) 또는 USED. 주문이 취소되면 USED 에서 ISSUED 로 돌아온다
  status: z.string(),
  usedOrderId: z.string().nullable(),
  issuedAt: z.string(),
  usedAt: z.string().nullable(),
});

export type ClaimableCoupon = z.infer<typeof claimable>;
export type MyCoupon = z.infer<typeof myCoupon>;

/** 지금 받을 수 있는 쿠폰(발급 기간 안), 남은 수량, 내가 받았는지 */
export async function claimableCoupons(): Promise<ClaimableCoupon[]> {
  return z.array(claimable).parse(await api<unknown>("/api/coupons"));
}

/**
 * 쿠폰 받기. 이미 받았으면 받은 쿠폰을 그대로 돌려준다(여러 번 눌러도 한 장).
 * 다 나갔거나 기간이 아니면 ApiError(409, problem.reason = soldOut | notIssuable)
 */
export async function claimCoupon(couponId: string): Promise<MyCoupon> {
  return myCoupon.parse(
    await api<unknown>(`/api/coupons/${encodeURIComponent(couponId)}/claim`, { method: "POST" }),
  );
}

/** 내가 받은 쿠폰 */
export async function myCoupons(): Promise<MyCoupon[]> {
  return z.array(myCoupon).parse(await api<unknown>("/api/coupons/mine"));
}
