// 게시물 폼 → coupon-service /admin/posts 본문 (ADR 0059). 규칙은 coupon-service PostContent 와 같다.
// 백엔드가 최종 검사하고, 여기서는 보내기 전에 알려 준다

export const TITLE_MAX_LENGTH = 60;
const DESCRIPTION_MAX_LENGTH = 300;
/** 공지는 설명이 본문이라 길게 */
const NOTICE_MAX_LENGTH = 1_000;
const MAX_SORT_ORDER = 999;
const KST_MS = 9 * 60 * 60 * 1000;
const DAY_MS = 24 * 60 * 60 * 1000;

export const PLACEMENT_LABEL = {
  EVENT: "이벤트",
  HOME_BANNER: "홈 배너",
  NOTICE: "공지",
  POPUP: "팝업",
} as const;
export const TONE_LABEL = { BLUE: "파랑", GREEN: "초록", DARK: "검정" } as const;

export type Placement = keyof typeof PLACEMENT_LABEL;
export type Tone = keyof typeof TONE_LABEL;

export type PostInput = {
  placement: Placement;
  title: string;
  description: string;
  couponId: string | null;
  linkPath: string | null;
  tone: Tone | null;
  sortOrder: number;
  startsAt: string;
  endsAt: string;
};

export function descriptionMaxLength(placement: Placement): number {
  return placement === "NOTICE" ? NOTICE_MAX_LENGTH : DESCRIPTION_MAX_LENGTH;
}

type Parsed = { ok: true; value: PostInput } | { ok: false; error: string };

/** 그 시각의 한국 날짜 "2026-12-27". 보는 곳과 상관없다 */
export function kstDay(time: string | number): string {
  return new Date(new Date(time).getTime() + KST_MS).toISOString().slice(0, 10);
}

/** 보이는 마지막 날. 끝 시각에는 이미 보이지 않으므로 0시에 끝나면 그 전날이다 */
export function lastKstDay(endsAt: string): string {
  return kstDay(Date.parse(endsAt) - 1);
}

/** 한국의 그날 0시 */
function startOfKstDay(day: string): number {
  return Date.parse(`${day}T00:00:00+09:00`);
}

const LINK_MAX_LENGTH = 200;
// 서버(PostContent)와 같은 규칙: 이 사이트의 경로나 다른 사이트의 https 주소
const LINK =
  /^(?:\/(?!\/)[^\s\\]*|https:\/\/(?:[A-Za-z0-9-]+\.)+[A-Za-z][A-Za-z0-9-]+(?:[/?#][^\s\\]*)?)$/;

/**
 * 기간은 날로 받는다: 첫날 0시부터 마지막 날이 끝날 때까지.
 * 고칠 때(current) 날을 바꾸지 않았으면 원래 시각을 그대로 둔다
 */
export function parsePostInput(
  formData: FormData,
  current?: { startsAt: string; endsAt: string },
): Parsed {
  const text = (name: string) => String(formData.get(name) ?? "").trim();
  const placement = text("placement") as Placement;
  const title = text("title");
  if (title.length === 0 || title.length > TITLE_MAX_LENGTH) {
    return { ok: false, error: `제목은 1~${TITLE_MAX_LENGTH}자로 입력하세요.` };
  }
  const description = text("description");
  if (description.length > descriptionMaxLength(placement)) {
    return { ok: false, error: `설명은 ${descriptionMaxLength(placement)}자까지 입력하세요.` };
  }
  const banner = placement === "HOME_BANNER";
  const linkPath = text("linkPath");
  // 팝업은 주소가 없어도 된다
  if (
    (banner || (placement === "POPUP" && linkPath)) &&
    (linkPath.length > LINK_MAX_LENGTH || !LINK.test(linkPath))
  ) {
    return {
      ok: false,
      error:
        "누르면 갈 주소는 /로 시작하는 이 사이트의 경로나 https://로 시작하는 주소로 입력하세요.",
    };
  }
  const sortOrder = text("sortOrder");
  if (!/^\d{1,3}$/.test(sortOrder)) {
    return { ok: false, error: `순서는 0~${MAX_SORT_ORDER} 정수로 입력하세요.` };
  }
  const firstDay = text("firstDay");
  const lastDay = text("lastDay");
  if (!firstDay || !lastDay || firstDay > lastDay) {
    return { ok: false, error: "끝나는 날은 시작하는 날과 같거나 뒤여야 합니다." };
  }
  const startsAt =
    current && kstDay(current.startsAt) === firstDay
      ? current.startsAt
      : new Date(startOfKstDay(firstDay)).toISOString();
  const endsAt =
    current && lastKstDay(current.endsAt) === lastDay
      ? current.endsAt
      : new Date(startOfKstDay(lastDay) + DAY_MS).toISOString();
  return {
    ok: true,
    value: {
      placement,
      title,
      description,
      couponId: placement === "EVENT" ? text("couponId") || null : null,
      linkPath: banner || placement === "POPUP" ? linkPath || null : null,
      tone: banner ? (text("tone") as Tone) : null,
      sortOrder: Number(sortOrder),
      startsAt,
      endsAt,
    },
  };
}

/** 목록 한 줄의 상태 */
export function postPhase(
  post: { enabled: boolean; startsAt: string; endsAt: string },
  now: Date,
): "off" | "scheduled" | "showing" | "ended" {
  const t = now.getTime();
  if (t >= Date.parse(post.endsAt)) {
    return "ended";
  }
  if (!post.enabled) {
    return "off";
  }
  return t < Date.parse(post.startsAt) ? "scheduled" : "showing";
}

export const POST_PHASE_LABEL = {
  off: "꺼짐",
  scheduled: "예정",
  showing: "보이는 중",
  ended: "끝남",
} as const;
