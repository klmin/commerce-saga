import { describe, expect, it } from "vitest";

import {
  awaitingRefundNews,
  cancellationView,
  isRefunding,
  refundView,
  wholeRefund,
} from "./refund";

describe("환불 상태 (ADR 0045)", () => {
  it("상태별 문구. 모르는 상태는 처리 중으로", () => {
    expect(refundView("PENDING").label).toBe("환불 처리 중");
    expect(refundView("REFUNDED")).toMatchObject({ label: "환불 완료", tone: "success" });
    expect(refundView("FAILED")).toMatchObject({ label: "환불 지연", tone: "danger" });
    expect(refundView("NEW_STATUS").label).toBe("환불 처리 중");
  });

  it("처리 중인 환불만 기다린다", () => {
    expect(isRefunding({ refunds: [{ status: "REFUNDED" }, { status: "PENDING" }] })).toBe(true);
    expect(isRefunding({ refunds: [{ status: "FAILED" }] })).toBe(false);
    // 옛 응답에는 refunds 가 없다
    expect(isRefunding({})).toBe(false);
  });

  it("주문 전체 환불은 취소 건이 없는 것", () => {
    const whole = { cancellationId: null, status: "PENDING" };
    expect(wholeRefund({ refunds: [{ cancellationId: "c1", status: "REFUNDED" }, whole] })).toBe(
      whole,
    );
    expect(
      wholeRefund({ refunds: [{ cancellationId: "c1", status: "REFUNDED" }] }),
    ).toBeUndefined();
  });

  it("취소 건: 되돌리는 중 → 환불 상태, 환불 정보가 없으면 완료", () => {
    expect(cancellationView({ status: "REQUESTED", refundStatus: "REFUNDED" }).label).toBe(
      "처리 중",
    );
    expect(cancellationView({ status: "COMPLETED", refundStatus: "PENDING" }).label).toBe(
      "환불 처리 중",
    );
    expect(cancellationView({ status: "COMPLETED", refundStatus: null }).label).toBe("완료");
    expect(cancellationView({ status: "COMPLETED" }).label).toBe("완료");
  });

  describe("환불 소식이 되돌리기보다 늦게 올 때", () => {
    const at = "2026-12-23T00:00:00Z";
    const soon = Date.parse(at) + 1_000;
    const late = Date.parse(at) + 60_000;
    const paid = [{ event: "PAYMENT_APPROVED" }, { event: "PAYMENT_CANCELLED" }];
    const cancelled = { status: "CANCELLED", updatedAt: at, refunds: [] };

    it("방금 끝난 취소 건에 돌려줄 현금이 있으면 기다린다", () => {
      const c = { status: "COMPLETED", refundAmount: 1_000, refundStatus: null, completedAt: at };
      const order = { ...cancelled, status: "COMPLETED" };
      expect(awaitingRefundNews({ ...order, cancellations: [c] }, [], soon)).toBe(true);
      // 이 기능 전의 취소(소식 없음), 포인트만 돌려준 취소, 소식이 온 취소는 기다리지 않는다
      expect(awaitingRefundNews({ ...order, cancellations: [c] }, [], late)).toBe(false);
      for (const known of [
        { ...c, refundAmount: 0 },
        { ...c, refundStatus: "FAILED" },
      ]) {
        expect(awaitingRefundNews({ ...order, cancellations: [known] }, [], soon)).toBe(false);
      }
    });

    it("승인된 결제를 통째로 취소했으면 기다린다. 결제 전 취소는 환불이 없다", () => {
      expect(awaitingRefundNews(cancelled, paid, soon)).toBe(true);
      expect(awaitingRefundNews(cancelled, paid, late)).toBe(false);
      expect(awaitingRefundNews(cancelled, [], soon)).toBe(false);
      const refunds = [{ cancellationId: null, status: "REFUNDED" }];
      expect(awaitingRefundNews({ ...cancelled, refunds }, paid, soon)).toBe(false);
    });
  });
});
