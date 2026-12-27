import { useQuery } from "@tanstack/react-query";
import { z } from "zod";

import { publicApi } from "@commerce/bff/api";

// 관리자가 올린 이벤트·홈 배너·공지·팝업 (coupon-service, Gateway /api/posts, ADR 0059). 켜졌고 기간 안인 것만 순서대로 온다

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

const notice = z.object({
  id: z.uuid(),
  placement: z.literal("NOTICE"),
  title: z.string(),
  description: z.string(),
  startsAt: z.string(),
});

const popup = z.object({
  id: z.uuid(),
  placement: z.literal("POPUP"),
  title: z.string(),
  description: z.string(),
  linkPath: z.string().nullable(),
});

const post = z.discriminatedUnion("placement", [event, banner, notice, popup]);
const PLACEMENTS: readonly string[] = ["EVENT", "HOME_BANNER", "NOTICE", "POPUP"];

export type EventPost = z.infer<typeof event>;
export type EventCoupon = NonNullable<EventPost["coupon"]>;
export type BannerPost = z.infer<typeof banner>;
export type NoticePost = z.infer<typeof notice>;

async function showingPosts() {
  const posts = z
    .array(z.looseObject({ placement: z.string() }))
    .parse(await publicApi<unknown>("/api/posts"));
  // 열어 둔 화면이 모르는 새 자리가 와도 나머지는 보인다
  return z.array(post).parse(posts.filter(({ placement }) => PLACEMENTS.includes(placement)));
}

export function usePosts() {
  return useQuery({ queryKey: ["posts"], queryFn: showingPosts });
}
