import { z } from "zod";

import { api } from "@commerce/bff/api";

// 관리자 권한 주기와 빼기 (auth-service /admin/users/roles, ADR 0067). 최고 관리자만 부를 수 있다

const member = z.object({
  id: z.string(),
  // 소셜로만 가입한 회원은 아이디가 없다
  loginId: z.string().nullable(),
  nickname: z.string(),
  admin: z.boolean(),
  superAdmin: z.boolean(),
});

const members = z.object({ items: z.array(member), hasNext: z.boolean() });

const changes = z.object({
  items: z.array(
    z.object({
      id: z.number().int(),
      user: z.string(),
      granted: z.boolean(),
      changedBy: z.string(),
      changedAt: z.string(),
    }),
  ),
  hasNext: z.boolean(),
});

export type Member = z.infer<typeof member>;

export function isSuperAdmin(me: { roles: readonly string[] }): boolean {
  return me.roles.includes("SUPER_ADMIN");
}

/** 아이디 앞부분이나 닉네임으로 찾는다. 비면 지금 관리자들 */
export async function findMembers(keyword: string) {
  const query = keyword ? `?keyword=${encodeURIComponent(keyword)}` : "";
  return members.parse(await api<unknown>(`/api/admin/users/roles${query}`));
}

export async function setAdmin(userId: string, admin: boolean): Promise<void> {
  await api<unknown>(`/api/admin/users/roles/${encodeURIComponent(userId)}/admin`, {
    method: admin ? "PUT" : "DELETE",
  });
}

export async function adminChanges(page: number) {
  return changes.parse(await api<unknown>(`/api/admin/users/roles/changes?page=${page}`));
}
