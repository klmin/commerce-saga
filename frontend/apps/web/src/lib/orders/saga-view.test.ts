import { describe, expect, it } from "vitest";

import {
  awaitingPayment,
  canCancel,
  cancelReasonText,
  failureMessage,
  historyKind,
  orderBadge,
  orderStatusLabel,
  sagaEventLabel,
  sagaStateLabel,
  sagaSteps,
} from "./saga-view";

const h = (...events: string[]) => events.map((event) => ({ event }));
const statuses = (steps: ReturnType<typeof sagaSteps>) =>
  Object.fromEntries(steps.map((s) => [s.key, s.note ? `${s.status}:${s.note}` : s.status]));

const withPointAndPay = { pointAmount: 300, paidAmount: 38_700 };

describe("sagaSteps", () => {
  it("정상 완료: 모든 단계 done", () => {
    const steps = sagaSteps(
      {
        state: "COMPLETED",
        history: h("STARTED", "STOCK_RESERVED", "POINT_USED", "PAYMENT_APPROVED"),
      },
      withPointAndPay,
    );
    expect(statuses(steps)).toEqual({
      stock: "done",
      point: "done",
      payment: "done",
      done: "done",
    });
  });

  it("진행 중: 지금 기다리는 단계가 current, 뒤는 pending", () => {
    const steps = sagaSteps(
      { state: "USING_POINT", history: h("STARTED", "STOCK_RESERVED") },
      withPointAndPay,
    );
    expect(statuses(steps)).toEqual({
      stock: "done",
      point: "current",
      payment: "pending",
      done: "pending",
    });
  });

  it("포인트를 안 쓰면 포인트 단계는 건너뛴다", () => {
    const steps = sagaSteps(
      { state: "PAYING", history: h("STARTED", "STOCK_RESERVED") },
      { pointAmount: 0, paidAmount: 10_000 },
    );
    expect(statuses(steps)).toMatchObject({ point: "skipped", payment: "current" });
  });

  it("품절: 재고 예약 실패 → 되돌릴 것 없이 취소", () => {
    const steps = sagaSteps(
      { state: "CANCELLED", history: h("STARTED", "STOCK_RESERVATION_FAILED") },
      withPointAndPay,
    );
    expect(statuses(steps)).toEqual({
      stock: "failed",
      point: "skipped:진행 안 함",
      payment: "skipped:진행 안 함",
      done: "failed:취소됨",
    });
  });

  it("결제 실패: 포인트 환불 → 재고 해제 역순으로 되돌림", () => {
    const steps = sagaSteps(
      {
        state: "CANCELLED",
        history: h(
          "STARTED",
          "STOCK_RESERVED",
          "POINT_USED",
          "PAYMENT_FAILED",
          "POINT_REFUNDED",
          "STOCK_RELEASED",
        ),
      },
      withPointAndPay,
    );
    expect(statuses(steps)).toEqual({
      stock: "undone:재고 해제",
      point: "undone:포인트 환불",
      payment: "failed",
      done: "failed:취소됨",
    });
  });

  it("되돌리는 중이면 그 단계에 표시", () => {
    const steps = sagaSteps(
      {
        state: "REFUNDING_POINT",
        history: h("STARTED", "STOCK_RESERVED", "POINT_USED", "PAYMENT_FAILED"),
      },
      withPointAndPay,
    );
    expect(statuses(steps)).toMatchObject({
      stock: "done",
      point: "current:포인트 환불 중",
      payment: "failed",
      done: "pending",
    });
  });

  it("결제 응답이 끝내 없으면 결제 취소부터 되돌린다", () => {
    const steps = sagaSteps(
      {
        state: "CANCELLED",
        history: h(
          "STARTED",
          "STOCK_RESERVED",
          "TIMEOUT_RESEND",
          "TIMEOUT_GIVE_UP",
          "PAYMENT_CANCELLED",
          "STOCK_RELEASED",
        ),
      },
      { pointAmount: 0, paidAmount: 10_000 },
    );
    expect(statuses(steps)).toEqual({
      stock: "undone:재고 해제",
      point: "skipped",
      payment: "undone:결제 취소",
      done: "failed:취소됨",
    });
  });
});

describe("사용자 취소 (ADR 0020)", () => {
  it("완료 후 취소: 결제 취소 → 포인트 환불 → 재고 반환, 마지막은 주문 취소", () => {
    const done = h("STARTED", "STOCK_RESERVED", "POINT_USED", "PAYMENT_APPROVED");
    const cancelling = sagaSteps(
      { state: "CANCELLING_PAYMENT", history: [...done, ...h("CANCEL_REQUESTED")] },
      withPointAndPay,
    );
    expect(statuses(cancelling)).toEqual({
      stock: "done",
      point: "done",
      payment: "current:결제 취소 중",
      done: "pending",
    });
    expect(cancelling.at(-1)?.label).toBe("주문 취소");

    const returning = sagaSteps(
      {
        state: "RETURNING_STOCK",
        history: [...done, ...h("CANCEL_REQUESTED", "PAYMENT_CANCELLED", "POINT_REFUNDED")],
      },
      withPointAndPay,
    );
    expect(statuses(returning).stock).toBe("current:재고 반환 중");

    const cancelled = sagaSteps(
      {
        state: "CANCELLED",
        history: [
          ...done,
          ...h("CANCEL_REQUESTED", "PAYMENT_CANCELLED", "POINT_REFUNDED", "STOCK_RETURNED"),
        ],
      },
      withPointAndPay,
    );
    expect(statuses(cancelled)).toEqual({
      stock: "undone:재고 반환",
      point: "undone:포인트 환불",
      payment: "undone:결제 취소",
      done: "done",
    });
  });

  it("완료 후 취소·반품 (ADR 0024): 일부만 취소하면 주문은 완료, 남은 줄까지 취소되면 되돌림", () => {
    const done = h("STARTED", "STOCK_RESERVED", "POINT_USED", "PAYMENT_APPROVED");
    const refunding = sagaSteps(
      { state: "PARTIAL_REFUNDING_PAYMENT", history: [...done, ...h("PARTIAL_CANCEL_REQUESTED")] },
      withPointAndPay,
    );
    expect(statuses(refunding)).toEqual({
      stock: "done",
      point: "done",
      payment: "current:결제 환불 중",
      done: "done",
    });

    const partialOnly = sagaSteps(
      {
        state: "COMPLETED",
        history: [
          ...done,
          ...h(
            "PARTIAL_CANCEL_REQUESTED",
            "PAYMENT_PARTIALLY_REFUNDED",
            "POINT_PARTIALLY_REFUNDED",
          ),
          ...h("STOCK_LINES_RETURNED"),
        ],
      },
      withPointAndPay,
    );
    expect(statuses(partialOnly)).toEqual({
      stock: "done",
      point: "done",
      payment: "done",
      done: "done",
    });
    expect(partialOnly.at(-1)?.label).toBe("주문 완료");

    const cancelled = sagaSteps(
      {
        state: "CANCELLED",
        history: [
          ...done,
          ...h(
            "PARTIAL_CANCEL_REQUESTED",
            "PAYMENT_PARTIALLY_REFUNDED",
            "POINT_PARTIALLY_REFUNDED",
          ),
          ...h("STOCK_LINES_RETURNED"),
        ],
      },
      withPointAndPay,
    );
    expect(statuses(cancelled)).toEqual({
      stock: "undone:재고 반환",
      point: "undone:포인트 환불",
      payment: "undone:결제 환불",
      done: "done",
    });
    expect(cancelled.at(-1)?.label).toBe("주문 취소");
  });

  it("배지와 취소 버튼: 요청 뒤에는 취소 요청됨, 취소된 주문은 취소 불가", () => {
    expect(orderBadge({ status: "COMPLETED", cancelRequestedAt: null }).label).toBe("주문 완료");
    expect(
      orderBadge({ status: "COMPLETED", cancelRequestedAt: "2026-11-28T00:00:00Z" }).label,
    ).toBe("취소 요청됨");
    expect(
      orderBadge({ status: "CANCELLED", cancelRequestedAt: "2026-11-28T00:00:00Z" }).label,
    ).toBe("취소됨");
    expect(orderBadge({ status: "PENDING", awaitingPayment: true }).label).toBe("결제 대기");
    expect(orderBadge({ status: "PENDING", awaitingPayment: false }).label).not.toBe("결제 대기");
    expect(
      orderBadge({
        status: "PENDING",
        awaitingPayment: true,
        cancelRequestedAt: "2026-11-28T00:00:00Z",
      }).label,
    ).toBe("취소 요청됨");
    expect(canCancel({ status: "PENDING" })).toBe(true);
    expect(canCancel({ status: "COMPLETED", cancelRequestedAt: null })).toBe(true);
    expect(canCancel({ status: "COMPLETED", cancelRequestedAt: "2026-11-28T00:00:00Z" })).toBe(
      false,
    );
    expect(canCancel({ status: "CANCELLED" })).toBe(false);
  });
});

describe("historyKind", () => {
  it("실패·재시도·보상·정방향을 구분한다", () => {
    expect(historyKind({ event: "STOCK_RESERVED", state: "USING_POINT" })).toBe("forward");
    expect(historyKind({ event: "PAYMENT_FAILED", state: "REFUNDING_POINT" })).toBe("failure");
    expect(historyKind({ event: "TIMEOUT_RESEND", state: "PAYING" })).toBe("retry");
    expect(historyKind({ event: "POINT_REFUNDED", state: "RELEASING_STOCK" })).toBe("compensation");
    expect(historyKind({ event: "STOCK_RELEASED", state: "CANCELLED" })).toBe("compensation");
  });
});

describe("sagaSteps 쿠폰 단계 (ADR 0028)", () => {
  const withCoupon = { pointAmount: 1_000, paidAmount: 21_000, couponDiscount: 3_000 };
  const completed = h("STARTED", "STOCK_RESERVED", "COUPON_USED", "POINT_USED", "PAYMENT_APPROVED");

  it("쿠폰을 쓰지 않은 주문에는 쿠폰 단계가 없다", () => {
    const steps = sagaSteps({ state: "COMPLETED", history: h("STARTED") }, withPointAndPay);
    expect(steps.map((s) => s.key)).toEqual(["stock", "point", "payment", "done"]);
  });

  it("정방향: 재고 → 쿠폰 → 포인트 → 결제", () => {
    expect(statuses(sagaSteps({ state: "COMPLETED", history: completed }, withCoupon))).toEqual({
      stock: "done",
      coupon: "done",
      point: "done",
      payment: "done",
      done: "done",
    });
    expect(
      statuses(
        sagaSteps({ state: "USING_COUPON", history: h("STARTED", "STOCK_RESERVED") }, withCoupon),
      ),
    ).toMatchObject({ stock: "done", coupon: "current", point: "pending" });
  });

  it("쿠폰 실패: 재고 해제 후 취소, 뒤 단계는 진행 안 함", () => {
    const steps = sagaSteps(
      {
        state: "CANCELLED",
        history: h("STARTED", "STOCK_RESERVED", "COUPON_USE_FAILED", "STOCK_RELEASED"),
      },
      withCoupon,
    );
    expect(statuses(steps)).toEqual({
      stock: "undone:재고 해제",
      coupon: "failed",
      point: "skipped:진행 안 함",
      payment: "skipped:진행 안 함",
      done: "failed:취소됨",
    });
  });

  it("결제 실패: 포인트 환불 → 쿠폰 복원 → 재고 해제", () => {
    const failed = h(
      "STARTED",
      "STOCK_RESERVED",
      "COUPON_USED",
      "POINT_USED",
      "PAYMENT_FAILED",
      "POINT_REFUNDED",
    );
    expect(
      statuses(sagaSteps({ state: "RESTORING_COUPON", history: failed }, withCoupon)),
    ).toMatchObject({
      coupon: "current:쿠폰 복원 중",
      point: "undone:포인트 환불",
      payment: "failed",
    });
    expect(
      statuses(
        sagaSteps(
          { state: "CANCELLED", history: [...failed, ...h("COUPON_RESTORED", "STOCK_RELEASED")] },
          withCoupon,
        ),
      ),
    ).toMatchObject({ stock: "undone:재고 해제", coupon: "undone:쿠폰 복원" });
  });

  it("완료 후 마지막 취소 건은 쿠폰을 복원하고, 일부만 취소하면 쿠폰은 그대로", () => {
    const lastCancel = [
      ...completed,
      ...h("PARTIAL_CANCEL_REQUESTED", "PAYMENT_PARTIALLY_REFUNDED", "POINT_PARTIALLY_REFUNDED"),
    ];
    expect(
      statuses(sagaSteps({ state: "PARTIAL_RESTORING_COUPON", history: lastCancel }, withCoupon)),
    ).toMatchObject({ coupon: "current:쿠폰 복원 중", done: "done" });
    const partial = [
      ...completed,
      ...h("PARTIAL_CANCEL_REQUESTED", "PAYMENT_PARTIALLY_REFUNDED", "STOCK_LINES_RETURNED"),
    ];
    expect(statuses(sagaSteps({ state: "COMPLETED", history: partial }, withCoupon))).toMatchObject(
      {
        coupon: "done",
      },
    );
  });

  it("쿠폰 실패와 복원은 실패·보상으로 칠한다", () => {
    expect(historyKind({ event: "COUPON_USE_FAILED", state: "RELEASING_STOCK" })).toBe("failure");
    expect(historyKind({ event: "COUPON_RESTORED", state: "RELEASING_STOCK" })).toBe(
      "compensation",
    );
    expect(historyKind({ event: "POINT_REFUNDED", state: "RESTORING_COUPON" })).toBe(
      "compensation",
    );
  });
});

describe("화면 문구에 서버의 코드·영문 원인을 보이지 않는다", () => {
  const h = (...events: string[]) => events.map((event) => ({ event }));

  it("실패 문장은 마지막 실패 기록으로 고르고 서버 원인 문구는 쓰지 않는다", () => {
    const saga = {
      state: "CANCELLED",
      failureReason: "insufficient stock: productId=0190",
      history: h("STARTED", "STOCK_RESERVATION_FAILED"),
    };
    expect(failureMessage(saga)).toBe("재고가 모자라 주문하지 못했습니다");
    expect(
      failureMessage({ ...saga, history: h("STARTED", "STOCK_RESERVED", "PAYMENT_FAILED") }),
    ).toBe("결제가 거절되어 주문하지 못했습니다");
    expect(failureMessage({ ...saga, history: h("STARTED", "TIMEOUT_GIVE_UP") })).toBe(
      "처리 응답이 오지 않아 주문을 취소했습니다",
    );
    expect(failureMessage({ ...saga, history: h("STARTED") })).toBe("주문을 처리하지 못했습니다");
    expect(
      failureMessage({ state: "COMPLETED", failureReason: null, history: h("STARTED") }),
    ).toBeNull();
  });

  it("사용자가 취소했으면 그 사실을", () => {
    const saga = {
      state: "CANCELLED",
      failureReason: "사용자 취소",
      history: h("STARTED", "CANCEL_REQUESTED"),
    };
    expect(failureMessage(saga)).toBe("요청하신 대로 주문을 취소했습니다");
    expect(cancelReasonText("사용자 취소", saga)).toBe("사용자 취소");
  });

  it("취소를 요청했어도 끝나기 전에는 취소했다고 하지 않는다", () => {
    expect(
      failureMessage({
        state: "CANCELLING_PAYMENT",
        failureReason: null,
        history: h("STARTED", "STOCK_RESERVED", "CANCEL_REQUESTED"),
      }),
    ).toBe("취소 요청을 처리하는 중입니다");
  });

  it("응답이 없어 되돌리는 중이면 취소했다고 하지 않는다", () => {
    const history = h("STARTED", "STOCK_RESERVED", "TIMEOUT_GIVE_UP");
    expect(failureMessage({ state: "RELEASING_STOCK", failureReason: "timeout", history })).toBe(
      "처리 응답이 오지 않아 주문을 취소하는 중입니다",
    );
    expect(failureMessage({ state: "CANCELLED", failureReason: "timeout", history })).toBe(
      "처리 응답이 오지 않아 주문을 취소했습니다",
    );
  });

  it("완료 뒤 전부 취소·반품은 실패가 아니라 사용자 취소", () => {
    const history = h(
      "STARTED",
      "PAYMENT_APPROVED",
      "PARTIAL_CANCEL_REQUESTED",
      "STOCK_LINES_RETURNED",
    );
    expect(failureMessage({ state: "CANCELLED", failureReason: "사용자 취소", history })).toBe(
      "요청하신 대로 주문을 취소했습니다",
    );
    // 일부만 취소·반품하면 주문은 그대로라 문구가 없다
    expect(failureMessage({ state: "COMPLETED", failureReason: null, history })).toBeNull();
  });

  it("취소 사유도 서버 문구 대신 실패 기록으로", () => {
    const saga = {
      state: "CANCELLED",
      history: h("STARTED", "STOCK_RESERVED", "POINT_USE_FAILED"),
    };
    expect(cancelReasonText("insufficient points", saga)).toBe(
      "포인트가 모자라 주문하지 못했습니다",
    );
    expect(cancelReasonText("insufficient points")).toBe("주문을 처리하지 못했습니다");
  });

  it("모르는 상태·기록은 코드 이름 대신 일반 문구", () => {
    expect(orderStatusLabel("SOMETHING_NEW").label).toBe("처리 중");
    expect(sagaStateLabel("SOMETHING_NEW")).toBe("처리 중");
    expect(sagaEventLabel("SOMETHING_NEW")).toBe("진행");
  });
});

describe("결제 대기 (ADR 0043)", () => {
  const reserved = h("STARTED", "STOCK_RESERVED", "POINT_USED");

  it("결제 대기 중이면 결제 단계가 진행 중이고 무엇을 기다리는지 보인다", () => {
    const steps = sagaSteps({ state: "AWAITING_PAYMENT", history: reserved }, withPointAndPay);
    expect(statuses(steps)).toEqual({
      stock: "done",
      point: "done",
      payment: "current:결제 기다리는 중",
      done: "pending",
    });
    expect(sagaStateLabel("AWAITING_PAYMENT")).toBe("결제 대기");
  });

  it("결제를 내면 결제 중, 승인되면 완료", () => {
    const submitted = [...reserved, ...h("PAYMENT_SUBMITTED")];
    expect(
      statuses(sagaSteps({ state: "PAYING", history: submitted }, withPointAndPay)).payment,
    ).toBe("current");
    expect(
      statuses(
        sagaSteps(
          { state: "COMPLETED", history: [...submitted, ...h("PAYMENT_APPROVED")] },
          withPointAndPay,
        ),
      ),
    ).toEqual({ stock: "done", point: "done", payment: "done", done: "done" });
    expect(sagaEventLabel("PAYMENT_SUBMITTED")).toBe("결제 요청");
    expect(historyKind({ event: "PAYMENT_SUBMITTED", state: "AWAITING_PAYMENT" })).toBe("forward");
    expect(historyKind({ event: "PAYMENT_SUBMITTED", state: "PAYING" })).toBe("forward");
  });

  it("결제하지 않은 채 시간이 지나면 결제 취소 없이 포인트 환불 → 재고 해제", () => {
    const expired = [...reserved, ...h("PAYMENT_WAIT_EXPIRED")];
    const refunding = sagaSteps({ state: "REFUNDING_POINT", history: expired }, withPointAndPay);
    expect(statuses(refunding)).toEqual({
      stock: "done",
      point: "current:포인트 환불 중",
      payment: "failed:결제 시간 지남",
      done: "pending",
    });
    const cancelled = sagaSteps(
      { state: "CANCELLED", history: [...expired, ...h("POINT_REFUNDED", "STOCK_RELEASED")] },
      withPointAndPay,
    );
    expect(statuses(cancelled)).toEqual({
      stock: "undone:재고 해제",
      point: "undone:포인트 환불",
      payment: "failed:결제 시간 지남",
      done: "failed:취소됨",
    });
    expect(historyKind({ event: "PAYMENT_WAIT_EXPIRED", state: "REFUNDING_POINT" })).toBe(
      "failure",
    );
    expect(sagaEventLabel("PAYMENT_WAIT_EXPIRED")).toBe("결제 시간 지남, 되돌리기 시작");
  });

  it("결제 시간이 지난 주문의 문구: 되돌리는 중과 끝난 뒤", () => {
    const history = [...reserved, ...h("PAYMENT_WAIT_EXPIRED")];
    expect(failureMessage({ state: "REFUNDING_POINT", failureReason: "x", history })).toBe(
      "결제하지 않은 채 시간이 지나 주문을 취소하는 중입니다",
    );
    expect(failureMessage({ state: "CANCELLED", failureReason: "x", history })).toBe(
      "결제하지 않은 채 시간이 지나 주문을 취소했습니다",
    );
  });

  it("결제 대기 중 취소하면 결제 단계는 진행하지 않은 것으로", () => {
    const steps = sagaSteps(
      {
        state: "CANCELLED",
        history: [...reserved, ...h("CANCEL_REQUESTED", "POINT_REFUNDED", "STOCK_RELEASED")],
      },
      withPointAndPay,
    );
    expect(statuses(steps)).toEqual({
      stock: "undone:재고 해제",
      point: "undone:포인트 환불",
      payment: "skipped:진행 안 함",
      done: "done",
    });
    expect(steps.at(-1)?.label).toBe("주문 취소");
  });

  it("결제 버튼은 결제 대기이고 낼 돈이 있고 취소를 요청하지 않은 진행 중 주문에만", () => {
    const order = { status: "PENDING", paidAmount: 24_700, cancelRequestedAt: null };
    expect(awaitingPayment({ state: "AWAITING_PAYMENT" }, order)).toBe(true);
    expect(awaitingPayment({ state: "PAYING" }, order)).toBe(false);
    expect(awaitingPayment({ state: "AWAITING_PAYMENT" }, { ...order, paidAmount: 0 })).toBe(false);
    expect(
      awaitingPayment(
        { state: "AWAITING_PAYMENT" },
        { ...order, cancelRequestedAt: "2026-12-21T00:00:00Z" },
      ),
    ).toBe(false);
    expect(awaitingPayment({ state: "AWAITING_PAYMENT" }, { ...order, status: "CANCELLED" })).toBe(
      false,
    );
  });
});
