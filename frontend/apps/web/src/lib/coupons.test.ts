import { describe, expect, it } from "vitest";

import {
  applicableCoupons,
  claimableForOrder,
  claimState,
  couponRejectionMessage,
  couponTerms,
  isApplicable,
  myCouponState,
} from "./coupons";

const NOW = new Date("2026-12-07T00:00:00Z");
const coupon = (
  over: Partial<{
    id: string;
    status: string;
    expiresAt: string;
    minOrderAmount: number;
    discountAmount: number;
  }> = {},
) => ({
  id: "c",
  status: "ISSUED",
  expiresAt: "2026-12-31T00:00:00Z",
  minOrderAmount: 20_000,
  discountAmount: 3_000,
  ...over,
});

describe("받은 쿠폰 상태", () => {
  it("USED 는 사용함, 만료 시각이 지났으면 기간 지남, 나머지는 사용 가능", () => {
    expect(myCouponState(coupon(), NOW)).toBe("usable");
    expect(myCouponState(coupon({ status: "USED" }), NOW)).toBe("used");
    expect(myCouponState(coupon({ expiresAt: "2026-12-07T00:00:00Z" }), NOW)).toBe("expired");
  });
});

describe("주문에 쓸 수 있는 쿠폰", () => {
  it("최소 주문 금액 이상이고 할인이 주문 금액 이하인 사용 가능 쿠폰만", () => {
    expect(isApplicable(coupon(), 25_000, NOW)).toBe(true);
    expect(isApplicable(coupon(), 20_000, NOW)).toBe(true);
    expect(isApplicable(coupon(), 19_999, NOW)).toBe(false);
    expect(isApplicable(coupon({ status: "USED" }), 25_000, NOW)).toBe(false);
    expect(isApplicable(coupon({ expiresAt: "2026-12-01T00:00:00Z" }), 25_000, NOW)).toBe(false);
    expect(isApplicable(coupon({ minOrderAmount: 0, discountAmount: 5_000 }), 4_000, NOW)).toBe(
      false,
    );
    expect(isApplicable(coupon({ minOrderAmount: 0 }), 0, NOW)).toBe(false);
  });

  it("할인 큰 순, 같으면 만료가 이른 순", () => {
    const list = applicableCoupons(
      [
        coupon({ id: "small", discountAmount: 1_000 }),
        coupon({ id: "late", expiresAt: "2026-12-30T00:00:00Z" }),
        coupon({ id: "early", expiresAt: "2026-12-10T00:00:00Z" }),
        coupon({ id: "used", status: "USED", discountAmount: 9_000 }),
      ],
      25_000,
      NOW,
    );
    expect(list.map((c) => c.id)).toEqual(["early", "late", "small"]);
  });
});

it("받아서 바로 쓸 쿠폰은 받지 않았고 남아 있으며 주문 금액에 맞는 것만", () => {
  const offer = (id: string, over: object = {}) => ({
    ...coupon({ id }),
    claimed: false,
    remainingQuantity: 1,
    ...over,
  });
  const list = claimableForOrder(
    [
      offer("small", { discountAmount: 1_000 }),
      offer("big"),
      offer("claimed", { claimed: true }),
      offer("soldOut", { remainingQuantity: 0 }),
      offer("minimum", { minOrderAmount: 30_000 }),
    ],
    25_000,
    NOW,
  );
  expect(list.map((c) => c.id)).toEqual(["big", "small"]);
});

describe("받기 버튼", () => {
  it("이미 받음 > 다 나감 > 받기", () => {
    expect(claimState({ claimed: true, remainingQuantity: 0 })).toBe("claimed");
    expect(claimState({ claimed: false, remainingQuantity: 0 })).toBe("soldOut");
    expect(claimState({ claimed: false, remainingQuantity: 1 })).toBe("claimable");
  });

  it("조건 문구", () => {
    expect(couponTerms({ discountAmount: 3_000, minOrderAmount: 20_000 })).toBe(
      "3,000원 할인 · 20,000원 이상 주문",
    );
    expect(couponTerms({ discountAmount: 500, minOrderAmount: 0 })).toBe("500원 할인");
  });
});

describe("주문 전 쿠폰 확인 거절 (409 couponRejection)", () => {
  it("이유별 문구, 모르는 이유는 쓸 수 없는 쿠폰", () => {
    expect(couponRejectionMessage("DISCOUNT_MISMATCH")).toContain("쿠폰 할인액이 바뀌었습니다");
    expect(couponRejectionMessage("ALREADY_USED")).toContain("이미 다른 주문에 쓴 쿠폰");
    expect(couponRejectionMessage("SOMETHING_NEW")).toContain("쓸 수 없는 쿠폰");
    expect(couponRejectionMessage("EXPIRED")).toContain("다시 고른 뒤 주문해 주세요");
  });
});
