import { describe, expect, it } from "vitest";

import { parsePaymentSuccess, paymentFailureText, paymentReturnUrls } from "./toss-return";

const ORDER = "01a20000-0000-7000-8000-000000000001";

describe("토스 결제창 돌아오는 주소 (ADR 0043)", () => {
  it("주문별 성공·실패 주소를 앞 경로와 함께 만든다", () => {
    expect(paymentReturnUrls(ORDER, "https://shop.example", "/")).toEqual({
      successUrl: `https://shop.example/orders/${ORDER}/payment/success`,
      failUrl: `https://shop.example/orders/${ORDER}/payment/fail`,
    });
    expect(paymentReturnUrls(ORDER, "https://x", "/web/").successUrl).toBe(
      `https://x/web/orders/${ORDER}/payment/success`,
    );
  });

  it("성공 쿼리에서 결제 키·금액을 읽는다", () => {
    const params = new URLSearchParams({
      paymentType: "NORMAL",
      orderId: ORDER,
      paymentKey: "pk",
      amount: "24700",
    });
    expect(parsePaymentSuccess(params, ORDER)).toEqual({ paymentKey: "pk", amount: 24_700 });
  });

  it("다른 주문·빈 키·이상한 금액이면 null", () => {
    const ok = { orderId: ORDER, paymentKey: "pk", amount: "100" };
    expect(parsePaymentSuccess(new URLSearchParams({ ...ok, orderId: "other" }), ORDER)).toBeNull();
    expect(parsePaymentSuccess(new URLSearchParams({ ...ok, paymentKey: "" }), ORDER)).toBeNull();
    expect(
      parsePaymentSuccess(new URLSearchParams({ ...ok, paymentKey: "k".repeat(201) }), ORDER),
    ).toBeNull();
    for (const amount of ["0", "-1", "1.5", "abc", ""]) {
      expect(parsePaymentSuccess(new URLSearchParams({ ...ok, amount }), ORDER), amount).toBeNull();
    }
  });

  it("실패 안내: 결제창을 닫았으면 취소, 아니면 토스 문구", () => {
    expect(
      paymentFailureText(new URLSearchParams({ code: "PAY_PROCESS_CANCELED", message: "x" })),
    ).toBe("결제를 취소했습니다.");
    expect(
      paymentFailureText(
        new URLSearchParams({ code: "REJECT_CARD_COMPANY", message: "카드 거절" }),
      ),
    ).toBe("결제하지 못했습니다: 카드 거절");
    expect(paymentFailureText(new URLSearchParams())).toBe("결제하지 못했습니다.");
  });
});
