/** 이벤트에서 주는 쿠폰의 조건. 쿠폰 자체는 coupon-service 마이그레이션(V2·V3)이 만들고, 값은 그것과 같아야 한다 */
type EventCoupon = { id: string; discountAmount: number; minOrderAmount: number };

export type ShopEvent = {
  id: string;
  title: string;
  description: string;
  coupon: EventCoupon;
  /** signup = 가입하면 저절로 받는다, claim = 회원이 버튼을 눌러 받는다 */
  method: "signup" | "claim";
  /** 선착순이면 남은 수량을 보인다 */
  limited?: boolean;
  endsAt: string;
};

const ENDS_AT = "2028-01-01T00:00:00+09:00";

/** 예시 이벤트 (ADR 0058). 내용을 바꾸려면 여기와 쿠폰 마이그레이션을 함께 고친다 */
export const SHOP_EVENTS: readonly ShopEvent[] = [
  {
    id: "signup",
    title: "신규가입 혜택",
    description: "가입하면 1,000P와 쿠폰 한 장을 바로 드립니다. 따로 신청하지 않아도 됩니다.",
    coupon: {
      id: "01900000-0000-7000-8004-000000000001",
      discountAmount: 3_000,
      minOrderAmount: 30_000,
    },
    method: "signup",
    endsAt: ENDS_AT,
  },
  {
    id: "everyone",
    title: "전 회원 감사 쿠폰",
    description: "회원이면 누구나 한 장씩 받을 수 있습니다.",
    coupon: {
      id: "01900000-0000-7000-8004-000000000002",
      discountAmount: 2_000,
      minOrderAmount: 20_000,
    },
    method: "claim",
    endsAt: ENDS_AT,
  },
  {
    id: "first-come",
    title: "선착순 100명 쿠폰",
    description: "먼저 받는 100명에게 한 장씩 드립니다. 다 나가면 끝납니다.",
    coupon: {
      id: "01900000-0000-7000-8004-000000000003",
      discountAmount: 5_000,
      minOrderAmount: 50_000,
    },
    method: "claim",
    limited: true,
    endsAt: ENDS_AT,
  },
];

export function eventEnded(event: ShopEvent, now: Date): boolean {
  return now.getTime() >= Date.parse(event.endsAt);
}
