import { api } from "@commerce/bff/api";
import { z } from "zod";

import type { PostInput } from "@/lib/post-input";

// 이벤트·홈 배너·공지·팝업 관리 (coupon-service /admin/posts, ADR 0059)

const post = z.object({
  id: z.uuid(),
  placement: z.enum(["EVENT", "HOME_BANNER", "NOTICE", "POPUP"]),
  title: z.string(),
  description: z.string(),
  couponId: z.uuid().nullable(),
  linkPath: z.string().nullable(),
  tone: z.enum(["BLUE", "GREEN", "DARK"]).nullable(),
  enabled: z.boolean(),
  sortOrder: z.number().int(),
  startsAt: z.string(),
  endsAt: z.string(),
});

export type AdminPost = z.infer<typeof post>;

/** 꺼졌거나 기간이 지난 것까지, 자리와 순서대로 */
export async function listPosts(): Promise<AdminPost[]> {
  return z.array(post).parse(await api<unknown>("/api/admin/posts"));
}

/** id 가 없으면 새로 만들고(켜진 상태), 있으면 내용을 통째로 바꾼다 */
export async function savePost(input: PostInput, id?: string): Promise<AdminPost> {
  return post.parse(
    await api<unknown>(id ? `/api/admin/posts/${encodeURIComponent(id)}` : "/api/admin/posts", {
      method: id ? "PUT" : "POST",
      body: JSON.stringify(input),
    }),
  );
}

export async function setPostEnabled(id: string, enabled: boolean): Promise<void> {
  await api<unknown>(`/api/admin/posts/${encodeURIComponent(id)}/enabled`, {
    method: "PUT",
    body: JSON.stringify({ enabled }),
  });
}
