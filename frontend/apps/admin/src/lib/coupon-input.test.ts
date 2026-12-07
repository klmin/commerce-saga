import { describe, expect, it } from "vitest";

import { couponPhase, parseCreateCouponInput } from "./coupon-input";

const NOW = new Date("2026-12-07T00:00:00Z");

function form(values: Record<string, string>): FormData {
  const data = new FormData();
  const base = {
    name: "겨울 할인",
    discountAmount: "3,000",
    minOrderAmount: "20000",
    totalQuantity: "100",
    issueDays: "7",
    useDays: "3",
  };
  for (const [k, v] of Object.entries({ ...base, ...values })) {
    data.set(k, v);
  }
  return data;
}

describe("쿠폰 만들기 입력", () => {
  it("발급 끝 = 지금 + 발급 일 수, 만료 = 발급 끝 + 사용 일 수", () => {
    expect(parseCreateCouponInput(form({}), NOW)).toEqual({
      ok: true,
      value: {
        name: "겨울 할인",
        discountAmount: 3_000,
        minOrderAmount: 20_000,
        totalQuantity: 100,
        issueEndsAt: "2026-12-14T00:00:00.000Z",
        expiresAt: "2026-12-17T00:00:00.000Z",
      },
    });
  });

  it("최소 주문 금액·사용 일 수는 비우면 0", () => {
    const parsed = parseCreateCouponInput(form({ minOrderAmount: "", useDays: "" }), NOW);
    expect(parsed).toMatchObject({
      ok: true,
      value: { minOrderAmount: 0, expiresAt: "2026-12-14T00:00:00.000Z" },
    });
  });

  it.each([
    [{ name: "  " }, /이름/],
    [{ name: "가".repeat(101) }, /이름/],
    [{ discountAmount: "0" }, /할인액/],
    [{ discountAmount: "-1" }, /할인액/],
    [{ minOrderAmount: "abc" }, /최소 주문/],
    [{ totalQuantity: "0" }, /수량/],
    [{ totalQuantity: "1000001" }, /수량/],
    [{ issueDays: "0" }, /받을 수 있는 기간/],
    [{ issueDays: "366" }, /받을 수 있는 기간/],
    [{ useDays: "1.5" }, /사용할 수 있는|쓸 수 있는/],
  ])("잘못된 값 %o 은 오류", (values, message) => {
    const parsed = parseCreateCouponInput(form(values), NOW);
    expect(parsed.ok).toBe(false);
    expect(parsed.ok ? "" : parsed.error).toMatch(message);
  });
});

describe("쿠폰 목록 상태", () => {
  const coupon = {
    issueStartsAt: "2026-12-01T00:00:00Z",
    issueEndsAt: "2026-12-10T00:00:00Z",
    totalQuantity: 3,
    issuedQuantity: 1,
  };

  it("발급 전 / 발급 중 / 다 나감 / 발급 끝", () => {
    expect(couponPhase(coupon, new Date("2026-11-30T00:00:00Z"))).toBe("scheduled");
    expect(couponPhase(coupon, NOW)).toBe("issuing");
    expect(couponPhase({ ...coupon, issuedQuantity: 3 }, NOW)).toBe("soldOut");
    expect(couponPhase(coupon, new Date("2026-12-10T00:00:00Z"))).toBe("ended");
  });
});
