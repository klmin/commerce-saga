// 주문·Saga 응답을 화면 문구와 단계로 바꾼다. 순수 함수라 서버·클라이언트 어디서나 쓴다.
// Saga 상태 전이는 order-service OrderSaga 와 같다: 재고 예약 → 쿠폰 사용(쓸 때만, ADR 0028) → 포인트 차감(쓸 때만)
// → 결제 대기(사용자가 결제할 때까지, ADR 0043) → 결제(낼 돈이 있을 때만, 둘 다) → 완료.
// 실패하면 이미 한 단계를 역순으로 되돌린다: (결제 취소) → 포인트 환불(차감했을 때만) → 쿠폰 복원(썼을 때만) → 재고 해제 → 취소 (ADR 0003)
// 사용자 취소(ADR 0020): 진행 중이면 다음 응답에서 위처럼 되돌린다
// 완료 후 취소·반품(ADR 0024): 취소 건마다 결제 환불 → 포인트 환불 → (마지막 줄까지 취소하는 건이면 쿠폰 복원) → 재고 반환.
// 마지막 줄까지 취소되면 주문 취소

type StatusTone = "progress" | "success" | "danger";

export const ORDER_STATUS_LABEL: Record<string, { label: string; tone: StatusTone }> = {
  PENDING: { label: "처리 중", tone: "progress" },
  COMPLETED: { label: "주문 완료", tone: "success" },
  CANCELLED: { label: "취소됨", tone: "danger" },
};

const CANCEL_REQUESTED_LABEL = { label: "취소 요청됨", tone: "progress" as const };

const AWAITING_PAYMENT_LABEL = { label: "결제 대기", tone: "progress" as const };

/** 주문 배지: 취소를 요청했고 아직 끝나지 않았으면 "취소 요청됨", 사용자가 결제할 차례면 "결제 대기" */
export function orderBadge(order: {
  status: string;
  cancelRequestedAt?: string | null;
  awaitingPayment?: boolean;
}) {
  if (order.cancelRequestedAt && order.status !== "CANCELLED") {
    return CANCEL_REQUESTED_LABEL;
  }
  if (order.awaitingPayment && order.status === "PENDING") {
    return AWAITING_PAYMENT_LABEL;
  }
  return orderStatusLabel(order.status);
}

/**
 * 주문 전체를 취소할 수 있는가 (취소되지 않았고 아직 요청하지 않음, ADR 0020). 진행 중이면 기한이 없다.
 * 완료된 주문은 남은 상품 전부의 취소·반품이라 기한(완료 후 7일) 안이고 진행 중인 취소 건이 없어야 한다 (ADR 0024)
 */
export function canCancel(
  order: {
    status: string;
    cancelRequestedAt?: string | null;
    returnableUntil?: string | null;
    cancellations?: { status: string }[];
  },
  now: Date = new Date(),
): boolean {
  if (order.status === "CANCELLED" || order.cancelRequestedAt) {
    return false;
  }
  if (order.status !== "COMPLETED") {
    return true;
  }
  const windowOver =
    Boolean(order.returnableUntil) && now.getTime() > Date.parse(order.returnableUntil as string);
  const inProgress = (order.cancellations ?? []).some((c) => c.status === "REQUESTED");
  return !windowOver && !inProgress;
}

export const SAGA_STATE_LABEL: Record<string, string> = {
  RESERVING_STOCK: "재고 예약 중",
  USING_COUPON: "쿠폰 사용 중",
  USING_POINT: "포인트 차감 중",
  AWAITING_PAYMENT: "결제 대기",
  PAYING: "결제 중",
  COMPLETED: "완료",
  CANCELLING_PAYMENT: "결제 취소 중",
  REFUNDING_POINT: "포인트 환불 중",
  RESTORING_COUPON: "쿠폰 복원 중",
  RELEASING_STOCK: "재고 해제 중",
  RETURNING_STOCK: "재고 반환 중",
  PARTIAL_REFUNDING_PAYMENT: "결제 환불 중",
  PARTIAL_REFUNDING_POINT: "포인트 환불 중",
  PARTIAL_RESTORING_COUPON: "쿠폰 복원 중",
  PARTIAL_RETURNING_STOCK: "재고 반환 중",
  CANCELLED: "취소",
};

export const SAGA_EVENT_LABEL: Record<string, string> = {
  STARTED: "주문 접수",
  STOCK_RESERVED: "재고 예약됨",
  STOCK_RESERVATION_FAILED: "재고 예약 실패",
  STOCK_RELEASED: "재고 해제됨",
  COUPON_USED: "쿠폰 사용됨",
  COUPON_USE_FAILED: "쿠폰 사용 실패",
  COUPON_RESTORED: "쿠폰 복원됨",
  POINT_USED: "포인트 차감됨",
  POINT_USE_FAILED: "포인트 차감 실패",
  POINT_REFUNDED: "포인트 환불됨",
  PAYMENT_SUBMITTED: "결제 요청",
  PAYMENT_WAIT_EXPIRED: "결제 시간 지남, 되돌리기 시작",
  PAYMENT_APPROVED: "결제 승인",
  PAYMENT_FAILED: "결제 실패",
  PAYMENT_CANCELLED: "결제 취소됨",
  TIMEOUT_RESEND: "응답 없음, 다시 요청",
  TIMEOUT_GIVE_UP: "응답 없음, 되돌리기 시작",
  CANCEL_REQUESTED: "취소 요청",
  STOCK_RETURNED: "재고 반환됨",
  PARTIAL_CANCEL_REQUESTED: "취소·반품 요청",
  PAYMENT_PARTIALLY_REFUNDED: "결제 환불됨",
  POINT_PARTIALLY_REFUNDED: "포인트 환불됨",
  STOCK_LINES_RETURNED: "재고 반환됨",
};

// 서버가 새 값을 보내도 화면에 코드 이름(영문 대문자)을 그대로 보이지 않는다
export function orderStatusLabel(status: string) {
  return ORDER_STATUS_LABEL[status] ?? { label: "처리 중", tone: "progress" as const };
}

export function sagaEventLabel(event: string): string {
  return SAGA_EVENT_LABEL[event] ?? "진행";
}

export function sagaStateLabel(state: string): string {
  return SAGA_STATE_LABEL[state] ?? "처리 중";
}

const FAILURE_MESSAGE: Record<string, string> = {
  STOCK_RESERVATION_FAILED: "재고가 모자라 주문하지 못했습니다",
  COUPON_USE_FAILED: "쿠폰을 쓸 수 없어 주문하지 못했습니다",
  POINT_USE_FAILED: "포인트가 모자라 주문하지 못했습니다",
  PAYMENT_FAILED: "결제가 거절되어 주문하지 못했습니다",
  TIMEOUT_GIVE_UP: "처리 응답이 오지 않아 주문을 취소했습니다",
  PAYMENT_WAIT_EXPIRED: "결제하지 않은 채 시간이 지나 주문을 취소했습니다",
};

/** 끝나기 전(되돌리는 중)에 쓰는 문장. 아직 취소되지 않았으므로 "취소했습니다"라고 하지 않는다 */
const FAILURE_IN_PROGRESS_MESSAGE: Record<string, string> = {
  TIMEOUT_GIVE_UP: "처리 응답이 오지 않아 주문을 취소하는 중입니다",
  PAYMENT_WAIT_EXPIRED: "결제하지 않은 채 시간이 지나 주문을 취소하는 중입니다",
};

/** order-service 가 사용자 취소에 남기는 사유 (OrderSaga.USER_CANCEL_REASON). 이것만 그대로 보인다 */
const USER_CANCEL_REASON = "사용자 취소";

/** 사용자가 주문 취소를 요청했는가 (ADR 0020) */
function cancelRequestedByUser(saga: SagaLike & { failureReason?: string | null }): boolean {
  return (
    saga.failureReason === USER_CANCEL_REASON ||
    saga.history.some((h) => h.event === "CANCEL_REQUESTED")
  );
}

/**
 * 주문이 왜 끝났는지 사용자에게 보일 문장. 서버의 실패 원인(failureReason)은 운영자용 영문 문구라 보이지 않고,
 * 마지막 실패 기록으로 고른다. 사용자 취소(결제 전 취소 요청, 완료 뒤 전부 취소·반품)는 끝났을 때만 "취소했습니다",
 * 아직 되돌리는 중이면 처리 중 문구. 실패 기록이 없으면 null
 */
export function failureMessage(saga: SagaLike & { failureReason?: string | null }): string | null {
  if (cancelRequestedByUser(saga)) {
    return saga.state === "CANCELLED"
      ? "요청하신 대로 주문을 취소했습니다"
      : "취소 요청을 처리하는 중입니다";
  }
  const failed = [...saga.history].reverse().find((h) => h.event in FAILURE_MESSAGE);
  if (failed && saga.state !== "CANCELLED" && failed.event in FAILURE_IN_PROGRESS_MESSAGE) {
    return FAILURE_IN_PROGRESS_MESSAGE[failed.event];
  }
  if (failed) {
    return FAILURE_MESSAGE[failed.event];
  }
  return saga.failureReason ? "주문을 처리하지 못했습니다" : null;
}

/** 주문의 취소 사유 문구. 사용자 취소가 아니면 서버 문구 대신 실패 기록으로 고른 문장 */
export function cancelReasonText(reason: string, saga?: SagaLike | null): string {
  if (reason === USER_CANCEL_REASON) {
    return reason;
  }
  return (
    (saga && failureMessage({ ...saga, failureReason: reason })) ?? "주문을 처리하지 못했습니다"
  );
}

const COMPENSATION_STATES = new Set([
  "CANCELLING_PAYMENT",
  "REFUNDING_POINT",
  "RESTORING_COUPON",
  "RELEASING_STOCK",
  "RETURNING_STOCK",
  "PARTIAL_REFUNDING_PAYMENT",
  "PARTIAL_REFUNDING_POINT",
  "PARTIAL_RESTORING_COUPON",
  "PARTIAL_RETURNING_STOCK",
  "CANCELLED",
]);
const FAILURE_EVENTS = new Set([
  "STOCK_RESERVATION_FAILED",
  "COUPON_USE_FAILED",
  "POINT_USE_FAILED",
  "PAYMENT_FAILED",
  "TIMEOUT_GIVE_UP",
  "PAYMENT_WAIT_EXPIRED",
]);

export type HistoryKind = "forward" | "retry" | "failure" | "compensation";

/** 타임라인 한 줄의 성격 (색) */
export function historyKind(step: { event: string; state: string }): HistoryKind {
  if (FAILURE_EVENTS.has(step.event)) {
    return "failure";
  }
  if (step.event === "TIMEOUT_RESEND") {
    return "retry";
  }
  if (COMPENSATION_STATES.has(step.state)) {
    return "compensation";
  }
  return "forward";
}

export type StepStatus = "done" | "current" | "failed" | "skipped" | "pending" | "undone";

export type SagaStep = {
  key: string;
  label: string;
  status: StepStatus;
  /** 되돌렸으면 무엇으로 되돌렸는지 */
  note?: string;
};

type SagaLike = {
  state: string;
  history: { event: string }[];
};

type AmountsLike = { pointAmount: number; paidAmount: number; couponDiscount?: number };

/**
 * 정방향 단계(재고·쿠폰·포인트·결제)마다 지금 어디까지 왔고, 실패했으면 무엇을 되돌렸는지.
 * 기록(history)에 남은 응답으로만 판단한다. 포인트를 안 쓰거나 낼 돈이 없으면 그 단계는 건너뛴다(OrderSaga 와 같다).
 * 쿠폰 단계는 쿠폰을 쓴 주문에만 보인다(대부분의 주문은 쿠폰이 없어 늘 "건너뜀"이면 소음)
 */
export function sagaSteps(
  saga: SagaLike & { failureReason?: string | null },
  order: AmountsLike,
): SagaStep[] {
  const events = new Set(saga.history.map((h) => h.event));
  const state = saga.state;

  const step = (
    key: string,
    label: string,
    opts: {
      skip: boolean;
      runningState: string;
      /** 사용자를 기다리는 동안의 상태 (결제: 결제 대기, ADR 0043). 이 단계를 진행 중으로 보이고 무엇을 기다리는지 적는다 */
      waiting?: { state: string; note: string };
      ok: string;
      fail: string;
      /** 실패 응답 대신 이 기록으로도 실패한다 (결제: 결제하지 않은 채 시간이 지남, ADR 0043) */
      altFail?: { event: string; note: string };
      undo: string;
      undoLabel: string;
      undoingState: string;
      /** 같은 단계를 다른 방법으로 되돌리는 경우 (재고: 완료 후 취소면 해제 대신 반환, ADR 0020) */
      altUndo?: { event: string; label: string; state: string };
      /**
       * 완료된 주문의 취소·반품(ADR 0024)으로 되돌리는 경우. 일부 상품만 취소하면 주문은 완료로 남으므로
       * 주문 전체가 취소됐을 때(CANCELLED)만 이 단계를 되돌린 것으로 본다. 줄 단위 표시는 주문 상세가 한다
       */
      partialUndo: { event: string; label: string; state: string };
    },
  ): SagaStep => {
    if (opts.skip) {
      return { key, label, status: "skipped" };
    }
    if (events.has(opts.undo)) {
      return { key, label, status: "undone", note: opts.undoLabel };
    }
    if (opts.altUndo && events.has(opts.altUndo.event)) {
      return { key, label, status: "undone", note: opts.altUndo.label };
    }
    if (state === "CANCELLED" && events.has(opts.partialUndo.event)) {
      return { key, label, status: "undone", note: opts.partialUndo.label };
    }
    if (events.has(opts.fail)) {
      return { key, label, status: "failed" };
    }
    if (opts.altFail && events.has(opts.altFail.event)) {
      return { key, label, status: "failed", note: opts.altFail.note };
    }
    if (state === opts.undoingState) {
      return { key, label, status: "current", note: `${opts.undoLabel} 중` };
    }
    if (opts.altUndo && state === opts.altUndo.state) {
      return { key, label, status: "current", note: `${opts.altUndo.label} 중` };
    }
    if (state === opts.partialUndo.state) {
      return { key, label, status: "current", note: `${opts.partialUndo.label} 중` };
    }
    if (events.has(opts.ok)) {
      return { key, label, status: "done" };
    }
    if (state === opts.runningState) {
      return { key, label, status: "current" };
    }
    if (opts.waiting && state === opts.waiting.state) {
      return { key, label, status: "current", note: opts.waiting.note };
    }
    // 앞 단계에서 실패해 취소됐으면 이 단계는 오지 않는다
    if (state === "CANCELLED") {
      return { key, label, status: "skipped", note: "진행 안 함" };
    }
    return { key, label, status: "pending" };
  };

  const steps = [
    step("stock", "재고 예약", {
      skip: false,
      runningState: "RESERVING_STOCK",
      ok: "STOCK_RESERVED",
      fail: "STOCK_RESERVATION_FAILED",
      undo: "STOCK_RELEASED",
      undoLabel: "재고 해제",
      undoingState: "RELEASING_STOCK",
      altUndo: { event: "STOCK_RETURNED", label: "재고 반환", state: "RETURNING_STOCK" },
      partialUndo: {
        event: "STOCK_LINES_RETURNED",
        label: "재고 반환",
        state: "PARTIAL_RETURNING_STOCK",
      },
    }),
    ...((order.couponDiscount ?? 0) > 0
      ? [
          step("coupon", "쿠폰 사용", {
            skip: false,
            runningState: "USING_COUPON",
            ok: "COUPON_USED",
            fail: "COUPON_USE_FAILED",
            undo: "COUPON_RESTORED",
            undoLabel: "쿠폰 복원",
            undoingState: "RESTORING_COUPON",
            // 쿠폰은 마지막 줄까지 취소하는 취소 건에서만 돌려받는다 (COUPON_RESTORED 는 위 undo 가 본다)
            partialUndo: {
              event: "COUPON_RESTORED",
              label: "쿠폰 복원",
              state: "PARTIAL_RESTORING_COUPON",
            },
          }),
        ]
      : []),
    step("point", "포인트 차감", {
      skip: order.pointAmount === 0,
      runningState: "USING_POINT",
      ok: "POINT_USED",
      fail: "POINT_USE_FAILED",
      undo: "POINT_REFUNDED",
      undoLabel: "포인트 환불",
      undoingState: "REFUNDING_POINT",
      partialUndo: {
        event: "POINT_PARTIALLY_REFUNDED",
        label: "포인트 환불",
        state: "PARTIAL_REFUNDING_POINT",
      },
    }),
    step("payment", "결제", {
      skip: order.paidAmount === 0,
      runningState: "PAYING",
      // 결제 대기(ADR 0043): 재고·쿠폰·포인트를 잡아 두고 사용자가 결제하기를 기다린다
      waiting: { state: "AWAITING_PAYMENT", note: "결제 기다리는 중" },
      ok: "PAYMENT_APPROVED",
      fail: "PAYMENT_FAILED",
      // 결제하지 않은 채 시간이 지나면 결제 승인을 부르지 않았으므로 결제 취소 없이 앞 단계부터 되돌린다
      altFail: { event: "PAYMENT_WAIT_EXPIRED", note: "결제 시간 지남" },
      undo: "PAYMENT_CANCELLED",
      undoLabel: "결제 취소",
      undoingState: "CANCELLING_PAYMENT",
      partialUndo: {
        event: "PAYMENT_PARTIALLY_REFUNDED",
        label: "결제 환불",
        state: "PARTIAL_REFUNDING_PAYMENT",
      },
    }),
  ];

  // 결제 응답이 끝내 없으면(TIMEOUT_GIVE_UP) 실패 응답 없이 결제 취소부터 되돌린다: 결제 단계는 "결제 취소"로 보인다
  return [...steps, lastStep(saga, events)];
}

/** 마지막 단계: 완료 또는 취소. 사용자가 요청한 취소는 요청대로 끝난 것이므로 실패로 보이지 않는다 */
function lastStep(
  saga: SagaLike & { failureReason?: string | null },
  events: ReadonlySet<string>,
): SagaStep {
  const key = "done";
  if (saga.state === "CANCELLED") {
    // 상품을 골라 취소·반품하다 마지막 줄까지 취소된 주문도 사용자가 요청한 취소다 (ADR 0024)
    return cancelRequestedByUser(saga) || events.has("PARTIAL_CANCEL_REQUESTED")
      ? { key, label: "주문 취소", status: "done" }
      : { key, label: "주문 취소", status: "failed", note: "취소됨" };
  }
  // 완료 후 취소·반품 중(PARTIAL_*)에도 주문은 아직 완료다
  const completed = saga.state === "COMPLETED" || saga.state.startsWith("PARTIAL_");
  return {
    key,
    // 취소를 요청했으면 마지막 단계는 "주문 취소"로 간다 (완료된 주문이라도)
    label: events.has("CANCEL_REQUESTED") ? "주문 취소" : "주문 완료",
    status: completed ? "done" : "pending",
  };
}

export function isFinished(state: string): boolean {
  return state === "COMPLETED" || state === "CANCELLED";
}

/**
 * 사용자가 지금 결제해야 하는가 (ADR 0043): Saga 가 결제 대기이고, 낼 돈이 있고, 취소를 요청하지 않은 진행 중 주문.
 * 취소를 요청하면 서버가 바로 되돌리므로 다시 읽기 전이라도 결제 버튼을 보이지 않는다
 */
export function awaitingPayment(
  saga: { state: string },
  order: { status: string; paidAmount: number; cancelRequestedAt?: string | null },
): boolean {
  return (
    saga.state === "AWAITING_PAYMENT" &&
    order.status === "PENDING" &&
    order.paidAmount > 0 &&
    !order.cancelRequestedAt
  );
}
