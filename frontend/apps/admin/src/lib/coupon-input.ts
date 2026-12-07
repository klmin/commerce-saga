// 관리자 쿠폰 만들기 폼 → coupon-service POST /admin/coupons 본문 (ADR 0028).
// 규칙은 coupon-service Coupon.create 와 같다(이름 1~100자, 할인 > 0, 최소 주문 >= 0, 수량 1~1,000,000,
// 발급 시작 < 발급 끝 <= 만료, 발급 끝 > 지금). 백엔드가 최종 검사하고, 여기서는 보내기 전에 알려 준다.
// 발급은 지금부터 시작하고, 기간은 날짜 대신 일 수로 받는다(발급 끝 = 지금 + 발급 일 수, 만료 = 발급 끝 + 사용 일 수)

export const NAME_MAX_LENGTH = 100;
export const MAX_QUANTITY = 1_000_000;
export const MAX_DAYS = 365;
const MAX_AMOUNT = 100_000_000;
const DAY_MS = 24 * 60 * 60 * 1000;

type Parsed<T> = { ok: true; value: T } | { ok: false; error: string };

export type CreateCouponInput = {
  name: string;
  discountAmount: number;
  minOrderAmount: number;
  totalQuantity: number;
  issueEndsAt: string;
  expiresAt: string;
};

/** 0 이상 정수 (천 단위 쉼표 허용). 아니면 undefined */
function wholeNumber(raw: FormDataEntryValue | null, max: number): number | undefined {
  const text = String(raw ?? "")
    .trim()
    .replaceAll(",", "");
  if (!/^\d{1,9}$/.test(text)) {
    return undefined;
  }
  const n = Number(text);
  return n <= max ? n : undefined;
}

export function parseCreateCouponInput(formData: FormData, now: Date): Parsed<CreateCouponInput> {
  const name = String(formData.get("name") ?? "").trim();
  if (name.length === 0 || name.length > NAME_MAX_LENGTH) {
    return { ok: false, error: `쿠폰 이름은 1~${NAME_MAX_LENGTH}자로 입력하세요.` };
  }
  const discountAmount = wholeNumber(formData.get("discountAmount"), MAX_AMOUNT);
  if (discountAmount === undefined || discountAmount === 0) {
    return { ok: false, error: "할인액은 1원 이상 정수로 입력하세요." };
  }
  const minOrderAmount = wholeNumber(formData.get("minOrderAmount") || "0", MAX_AMOUNT);
  if (minOrderAmount === undefined) {
    return { ok: false, error: "최소 주문 금액은 0 이상 정수로 입력하세요." };
  }
  const totalQuantity = wholeNumber(formData.get("totalQuantity"), MAX_QUANTITY);
  if (totalQuantity === undefined || totalQuantity === 0) {
    return {
      ok: false,
      error: `수량은 1~${MAX_QUANTITY.toLocaleString("ko-KR")}장으로 입력하세요.`,
    };
  }
  const issueDays = wholeNumber(formData.get("issueDays"), MAX_DAYS);
  if (issueDays === undefined || issueDays === 0) {
    return { ok: false, error: `받을 수 있는 기간은 1~${MAX_DAYS}일로 입력하세요.` };
  }
  const useDays = wholeNumber(formData.get("useDays") || "0", MAX_DAYS);
  if (useDays === undefined) {
    return { ok: false, error: `발급이 끝난 뒤 쓸 수 있는 기간은 0~${MAX_DAYS}일로 입력하세요.` };
  }
  const issueEnds = now.getTime() + issueDays * DAY_MS;
  return {
    ok: true,
    value: {
      name,
      discountAmount,
      minOrderAmount,
      totalQuantity,
      issueEndsAt: new Date(issueEnds).toISOString(),
      expiresAt: new Date(issueEnds + useDays * DAY_MS).toISOString(),
    },
  };
}

/** 목록 한 줄의 상태: 발급 전 / 발급 중 / 다 나감 / 발급 끝 */
export function couponPhase(
  coupon: {
    issueStartsAt: string;
    issueEndsAt: string;
    totalQuantity: number;
    issuedQuantity: number;
  },
  now: Date,
): "scheduled" | "issuing" | "soldOut" | "ended" {
  const t = now.getTime();
  if (t < Date.parse(coupon.issueStartsAt)) {
    return "scheduled";
  }
  if (t >= Date.parse(coupon.issueEndsAt)) {
    return "ended";
  }
  return coupon.issuedQuantity >= coupon.totalQuantity ? "soldOut" : "issuing";
}

export const COUPON_PHASE_LABEL = {
  scheduled: "발급 전",
  issuing: "발급 중",
  soldOut: "다 나감",
  ended: "발급 끝",
} as const;
