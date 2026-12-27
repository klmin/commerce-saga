import { useQuery } from "@tanstack/react-query";
import { z } from "zod";

import { publicApi } from "@commerce/bff/api";

// 관리자가 올린 이벤트와 홈 배너 (coupon-service, Gateway /api/posts, ADR 0059). 켜졌고 기간 안인 것만 순서대로 온다

const event = z.object({
  id: z.uuid(),
  placement: z.literal("EVENT"),
  title: z.string(),
  description: z.string(),
  endsAt: z.string(),
  coupon: z
    .object({
      id: z.uuid(),
      discountAmount: z.number().int(),
      minOrderAmount: z.number().int(),
      remainingQuantity: z.number().int(),
      signup: z.boolean(),
    })
    .nullable(),
});

const banner = z.object({
  id: z.uuid(),
  placement: z.literal("HOME_BANNER"),
  title: z.string(),
  description: z.string(),
  linkPath: z.string(),
  tone: z.enum(["BLUE", "GREEN", "DARK"]),
});

export type EventPost = z.infer<typeof event>;
export type EventCoupon = NonNullable<EventPost["coupon"]>;
export type BannerPost = z.infer<typeof banner>;

async function showingPosts() {
  return z
    .array(z.discriminatedUnion("placement", [event, banner]))
    .parse(await publicApi<unknown>("/api/posts"));
}

export function usePosts() {
  return useQuery({ queryKey: ["posts"], queryFn: showingPosts });
}
