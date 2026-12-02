import { describe, expect, it } from "vitest";

import {
  canReturnItems,
  hasCancellationInProgress,
  isReturnWindowOver,
  refundPreview,
  remainingLines,
} from "./cancellation";
import { canCancel } from "./saga-view";

const KEYBOARD = "01900000-0000-7000-8000-000000000001";
const MOUSE = "01900000-0000-7000-8000-000000000002";
const NOW = new Date("2026-12-02T00:00:00Z");

// 키보드 39,000 + 마우스 25,000 = 64,000, 포인트 1,000 → 결제 63,000
const completed = {
  status: "COMPLETED",
  paidAmount: 63_000,
  lines: [
    { productId: KEYBOARD, quantity: 1, unitPrice: 39_000 },
    { productId: MOUSE, quantity: 1, unitPrice: 25_000 },
  ],
  returnableUntil: "2026-12-09T00:00:00Z",
  cancellations: [],
};

describe("완료된 주문의 상품별 취소·반품 (ADR 0024)", () => {
  it("완료됐고 기한 안이면 상품을 골라 취소할 수 있다", () => {
    expect(canReturnItems(completed, NOW)).toBe(true);
    expect(isReturnWindowOver(completed, NOW)).toBe(false);
  });

  it("기한이 지나거나, 진행 중인 취소가 있거나, 완료 전이면 고를 수 없다", () => {
    expect(canReturnItems(completed, new Date("2026-12-09T00:00:01Z"))).toBe(false);
    expect(
      canReturnItems(
        { ...completed, cancellations: [{ status: "REQUESTED", refundAmount: 25_000 }] },
        NOW,
      ),
    ).toBe(false);
    expect(canReturnItems({ ...completed, status: "PENDING", returnableUntil: null }, NOW)).toBe(
      false,
    );
    expect(canReturnItems({ ...completed, cancelRequestedAt: "2026-12-01T00:00:00Z" }, NOW)).toBe(
      false,
    );
  });

  it("현금 먼저 돌려주고, 남은 결제 금액을 넘는 만큼은 포인트로", () => {
    expect(refundPreview(completed, [MOUSE])).toEqual({ amount: 25_000, cash: 25_000, point: 0 });

    const afterMouse = {
      ...completed,
      lines: [completed.lines[0], { ...completed.lines[1], cancelled: true }],
      cancellations: [{ status: "COMPLETED", refundAmount: 25_000 }],
    };
    expect(remainingLines(afterMouse).map((l) => l.productId)).toEqual([KEYBOARD]);
    // 남은 결제 금액 38,000 → 현금 38,000 + 포인트 1,000. 합이 처음 결제·포인트와 같다
    expect(refundPreview(afterMouse, [KEYBOARD])).toEqual({
      amount: 39_000,
      cash: 38_000,
      point: 1_000,
    });
    // 이미 취소된 줄은 세지 않는다
    expect(refundPreview(afterMouse, [MOUSE])).toEqual({ amount: 0, cash: 0, point: 0 });
  });

  it("진행 중인 취소 건이 있는지", () => {
    expect(hasCancellationInProgress(completed)).toBe(false);
    expect(
      hasCancellationInProgress({ cancellations: [{ status: "REQUESTED", refundAmount: 0 }] }),
    ).toBe(true);
    expect(hasCancellationInProgress({})).toBe(false);
  });

  it("주문 전체 취소: 완료된 주문은 기한 안이고 진행 중인 취소가 없을 때만", () => {
    expect(canCancel(completed, NOW)).toBe(true);
    expect(canCancel(completed, new Date("2026-12-10T00:00:00Z"))).toBe(false);
    expect(canCancel({ ...completed, cancellations: [{ status: "REQUESTED" }] }, NOW)).toBe(false);
    // 진행 중인 주문은 기한이 없다
    expect(canCancel({ status: "PENDING" }, new Date("2030-01-01T00:00:00Z"))).toBe(true);
  });
});
