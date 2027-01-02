// 포인트·결제·알림 목록 응답을 화면 문구로 바꾼다. 순수 함수라 서버·클라이언트 어디서나 쓴다.

export type Tone = "progress" | "success" | "danger" | "muted";

export type PointEntryView = {
  title: string;
  /** 잔액에 반영된 변화. 거절·환불된 사용은 0 */
  delta: number;
  /** 원래 금액 (취소선 등으로 보여 줄 때) */
  amount: number;
  status: { label: string; tone: Tone };
};

const POINT_USAGE_STATUS: Record<string, { label: string; tone: Tone }> = {
  USED: { label: "사용", tone: "success" },
  REJECTED: { label: "사용 안 됨", tone: "danger" },
  REFUNDED: { label: "환불됨", tone: "muted" },
};

const GRANT_TITLE: Record<string, string> = {
  SIGNUP_BONUS: "가입 축하 포인트",
};

/**
 * 포인트 내역 한 줄. kind 가 ORDER 면 주문 사용(USED·REJECTED·REFUNDED), 그 밖은 지급(GRANTED)
 * - USED: 잔액 −amount
 * - REJECTED(잔액 부족 등): 차감하지 않았다 → 0
 * - REFUNDED(주문 취소로 보상): 차감했다가 돌려줬다 → 0
 */
export function pointEntryView(entry: {
  kind: string;
  amount: number;
  status: string;
}): PointEntryView {
  if (entry.kind !== "ORDER") {
    return {
      title: GRANT_TITLE[entry.kind] ?? "포인트 지급",
      delta: entry.amount,
      amount: entry.amount,
      status: { label: "지급", tone: "success" },
    };
  }
  return {
    title: "주문에 사용",
    delta: entry.status === "USED" ? -entry.amount : 0,
    amount: entry.amount,
    status: POINT_USAGE_STATUS[entry.status] ?? { label: "처리 중", tone: "progress" },
  };
}

const PAYMENT_STATUS: Record<string, { label: string; tone: Tone }> = {
  APPROVED: { label: "결제 완료", tone: "success" },
  DECLINED: { label: "결제 거절", tone: "danger" },
  UNKNOWN: { label: "결과 확인 중", tone: "progress" },
  CANCELLED: { label: "결제 전 취소", tone: "muted" },
  REFUNDED: { label: "환불됨", tone: "muted" },
  REFUND_FAILED: { label: "환불 지연", tone: "progress" },
};

export function paymentStatusLabel(status: string): { label: string; tone: Tone } {
  return PAYMENT_STATUS[status] ?? { label: "처리 중", tone: "progress" };
}

const NOTIFICATION_TYPE: Record<string, { label: string; tone: Tone }> = {
  OrderCompleted: { label: "주문 완료", tone: "success" },
  OrderCancelled: { label: "주문 취소", tone: "danger" },
  OrderPartiallyCancelled: { label: "부분 취소", tone: "muted" },
  RestockAvailable: { label: "재입고", tone: "success" },
};

/** 알림을 누르면 갈 곳: 주문 알림은 주문 상세, 재입고 알림은 상품 상세. 둘 다 없으면 없음 */
export function notificationLink(n: { orderId?: string; productId?: string }): string | undefined {
  if (n.orderId) {
    return `/orders/${encodeURIComponent(n.orderId)}`;
  }
  if (n.productId) {
    return `/products/${encodeURIComponent(n.productId)}`;
  }
  return undefined;
}

/** 안 읽은 알림인지. readAt 이 아예 없으면(배포 중인 옛 서버) 안 읽음으로 강조하지 않는다 */
export function isUnread(n: { readAt?: string | null }): boolean {
  return n.readAt === null;
}

/** 헤더 숫자: 99 를 넘으면 99+ */
export function unreadBadge(count: number): string {
  return count > 99 ? "99+" : String(count);
}

export function notificationTypeLabel(type: string): { label: string; tone: Tone } {
  return NOTIFICATION_TYPE[type] ?? { label: "알림", tone: "muted" };
}

/** 부호를 붙인 포인트 (+1,000P, −300P, 0P) */
export function signedPoints(delta: number): string {
  const abs = Math.abs(delta).toLocaleString("ko-KR");
  if (delta > 0) {
    return `+${abs}P`;
  }
  return delta < 0 ? `−${abs}P` : "0P";
}
