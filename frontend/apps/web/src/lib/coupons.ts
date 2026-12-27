// 쿠폰 화면 규칙 (ADR 0028). 순수 함수라 화면과 테스트가 같이 쓴다.
// 쿠폰을 쓸 수 있는지는 coupon-service 가 쿠폰 단계에서 최종 판단한다(받은 사람·상태·만료·최소 주문 금액·할인액).
// 화면은 왕복 없이 고를 수 있는 것만 보여 준다

type CouponLike = {
  status: string;
  expiresAt: string;
  minOrderAmount: number;
  discountAmount: number;
};

/** 받은 쿠폰의 상태 문구: 쓸 수 있음 / 사용함 / 기간 지남 */
export function myCouponState(coupon: CouponLike, now: Date): "usable" | "used" | "expired" {
  if (coupon.status === "USED") {
    return "used";
  }
  return now.getTime() >= Date.parse(coupon.expiresAt) ? "expired" : "usable";
}

export const MY_COUPON_STATE_LABEL = {
  usable: "사용 가능",
  used: "사용함",
  expired: "기간 지남",
} as const;

/**
 * 이 주문 금액에 쓸 수 있는가: 쓸 수 있는 상태이고, 최소 주문 금액 이상이고, 할인이 주문 금액을 넘지 않는다
 * (order-service 는 포인트 + 할인 <= 주문 금액을 본다)
 */
export function isApplicable(coupon: CouponLike, total: number, now: Date): boolean {
  return (
    myCouponState(coupon, now) === "usable" &&
    total > 0 &&
    total >= coupon.minOrderAmount &&
    coupon.discountAmount <= total
  );
}

/** 주문에 고를 수 있는 쿠폰 (할인 큰 순, 같으면 만료가 이른 순) */
export function applicableCoupons<C extends CouponLike>(
  coupons: readonly C[],
  total: number,
  now: Date,
): C[] {
  return coupons
    .filter((c) => isApplicable(c, total, now))
    .sort(
      (a, b) =>
        b.discountAmount - a.discountAmount || Date.parse(a.expiresAt) - Date.parse(b.expiresAt),
    );
}

/** 받으면 이 주문에 바로 쓸 수 있는 쿠폰 (아직 받지 않았고 남아 있는 것) */
export function claimableForOrder<
  C extends Omit<CouponLike, "status"> & { claimed: boolean; remainingQuantity: number },
>(coupons: readonly C[], total: number, now: Date): C[] {
  return applicableCoupons(
    coupons.filter((c) => claimState(c) === "claimable").map((c) => ({ ...c, status: "ISSUED" })),
    total,
    now,
  );
}

const COUPON_REJECTION_MESSAGE: Record<string, string> = {
  DISCOUNT_MISMATCH: "쿠폰 할인액이 바뀌었습니다",
  ALREADY_USED: "이미 다른 주문에 쓴 쿠폰입니다",
  EXPIRED: "사용 기간이 지난 쿠폰입니다",
  BELOW_MIN_ORDER_AMOUNT: "주문 금액이 쿠폰의 최소 주문 금액보다 적습니다",
  COUPON_NOT_FOUND: "쓸 수 없는 쿠폰입니다",
};

/**
 * 주문 전 쿠폰 확인에서 거절됐을 때(409 couponRejection) 안내 (ADR 0030). 주문은 만들어지지 않았고, 화면은 고른 쿠폰을 빼고
 * 내 쿠폰을 다시 읽는다. 모르는 이유는 "쓸 수 없는 쿠폰"으로
 */
export function couponRejectionMessage(reason: string): string {
  const why = COUPON_REJECTION_MESSAGE[reason] ?? COUPON_REJECTION_MESSAGE.COUPON_NOT_FOUND;
  return `${why}. 주문하지 않았습니다. 쿠폰을 다시 고른 뒤 주문해 주세요.`;
}

/** 받을 수 있는 쿠폰 버튼 상태: 이미 받음 / 다 나감 / 받기 */
export function claimState(coupon: {
  claimed: boolean;
  remainingQuantity: number;
}): "claimed" | "soldOut" | "claimable" {
  if (coupon.claimed) {
    return "claimed";
  }
  return coupon.remainingQuantity <= 0 ? "soldOut" : "claimable";
}

/** 쿠폰 조건 한 줄: "3,000원 할인 · 20,000원 이상" */
export function couponTerms(coupon: { discountAmount: number; minOrderAmount: number }): string {
  const discount = `${coupon.discountAmount.toLocaleString("ko-KR")}원 할인`;
  return coupon.minOrderAmount > 0
    ? `${discount} · ${coupon.minOrderAmount.toLocaleString("ko-KR")}원 이상 주문`
    : discount;
}

/** 마지막 날. 끝 시각에는 이미 끝났으므로 0시에 끝나면 그 전날이다 */
export function lastDay(endsAt: string): string {
  return new Date(Date.parse(endsAt) - 1).toLocaleDateString("ko-KR", {
    timeZone: "Asia/Seoul",
    dateStyle: "long",
  });
}
