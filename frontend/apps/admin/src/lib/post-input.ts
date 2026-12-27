// 게시물 폼 → coupon-service /admin/posts 본문 (ADR 0059). 규칙은 coupon-service PostContent 와 같다.
// 백엔드가 최종 검사하고, 여기서는 보내기 전에 알려 준다

export const TITLE_MAX_LENGTH = 60;
export const DESCRIPTION_MAX_LENGTH = 300;
const MAX_SORT_ORDER = 999;
const KST_MS = 9 * 60 * 60 * 1000;

export const PLACEMENT_LABEL = { EVENT: "이벤트", HOME_BANNER: "홈 배너" } as const;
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

type Parsed = { ok: true; value: PostInput } | { ok: false; error: string };

/** ISO 시각 → datetime-local 입력 값. 보는 곳과 상관없이 한국 시간 */
export function toKstInput(time: string | number): string {
  return new Date(new Date(time).getTime() + KST_MS).toISOString().slice(0, 16);
}

function fromKstInput(raw: string): string | undefined {
  const time = Date.parse(`${raw}:00+09:00`);
  return Number.isNaN(time) ? undefined : new Date(time).toISOString();
}

export function parsePostInput(formData: FormData): Parsed {
  const text = (name: string) => String(formData.get(name) ?? "").trim();
  const placement: Placement = text("placement") === "HOME_BANNER" ? "HOME_BANNER" : "EVENT";
  const title = text("title");
  if (title.length === 0 || title.length > TITLE_MAX_LENGTH) {
    return { ok: false, error: `제목은 1~${TITLE_MAX_LENGTH}자로 입력하세요.` };
  }
  const description = text("description");
  if (description.length > DESCRIPTION_MAX_LENGTH) {
    return { ok: false, error: `설명은 ${DESCRIPTION_MAX_LENGTH}자까지 입력하세요.` };
  }
  const linkPath = text("linkPath");
  if (placement === "HOME_BANNER" && !/^\/(?!\/)[^\s\\]{0,199}$/.test(linkPath)) {
    return { ok: false, error: "누르면 갈 주소는 /로 시작하는 이 사이트의 경로로 입력하세요." };
  }
  const sortOrder = text("sortOrder");
  if (!/^\d{1,3}$/.test(sortOrder)) {
    return { ok: false, error: `순서는 0~${MAX_SORT_ORDER} 정수로 입력하세요.` };
  }
  const startsAt = fromKstInput(text("startsAt"));
  const endsAt = fromKstInput(text("endsAt"));
  if (!startsAt || !endsAt || startsAt >= endsAt) {
    return { ok: false, error: "시작과 끝을 입력하고, 끝은 시작보다 뒤로 하세요." };
  }
  const banner = placement === "HOME_BANNER";
  return {
    ok: true,
    value: {
      placement,
      title,
      description,
      couponId: banner ? null : text("couponId") || null,
      linkPath: banner ? linkPath : null,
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
