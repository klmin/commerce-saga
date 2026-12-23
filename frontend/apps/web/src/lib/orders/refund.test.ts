import { describe, expect, it } from "vitest";

import { cancellationView, isRefunding, refundView, wholeRefund } from "./refund";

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
});
