import { z } from "zod";

import { apiIfSignedIn } from "./api";
import { shortId } from "./short-id";

const me = z.object({
  // 사용자 id: UUID(v7) 문자열 (ADR 0018)
  userId: z.string(),
  // 로그인 아이디와 화면에 보일 이름. 이 값이 생기기 전에 로그인한 세션이면 없다
  loginId: z.string().nullish(),
  nickname: z.string().nullish(),
  roles: z.array(z.string()),
  // 로그인 기기 화면 주소 (인증 화면, 후속 5-6). 옛 Gateway 는 보내지 않는다
  devicesUrl: z.string().optional(),
  // 내 계정 화면 주소 (인증 화면, ADR 0044). 끈 환경은 null, 옛 Gateway 는 보내지 않는다
  accountUrl: z.string().nullish(),
  // 로그인된 채 사용자 화면으로 가는 주소. 옛 Gateway 는 보내지 않는다
  shopUrl: z.string().optional(),
});

export type Me = z.infer<typeof me>;

/** 헤더에 보일 이름: 닉네임. 닉네임이 생기기 전에 로그인한 세션이면 로그인 아이디, 그것도 없으면 "사용자 #id 끝 8자" */
export function displayName({
  nickname,
  loginId,
  userId,
}: Pick<Me, "nickname" | "loginId" | "userId">): string {
  const name = nickname ?? loginId;
  return name ? `${name}님` : `사용자 #${shortId(userId)}`;
}

/** 지금 로그인한 사용자 (Gateway 가 BFF 세션으로 답한다). 로그인하지 않았으면 null */
export async function getMe(): Promise<Me | null> {
  return me.nullable().parse(await apiIfSignedIn<unknown>("/api/me"));
}
