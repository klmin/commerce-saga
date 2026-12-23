import type { Product, ProductId } from "@/lib/products";

// 백엔드(order-service) 규칙과 같다. 백엔드가 최종 검사하고, 여기서는 왕복 없이 바로 알려 주려고 한 번 더 본다
export const MAX_QUANTITY = 1_000;
const IDEMPOTENCY_KEY = /^[\x21-\x7e]{1,100}$/;

export type OrderFormValues = {
  /** 상품 id → 수량 (0 이면 주문 안 함) */
  quantities: Record<ProductId, number>;
  pointAmount: number;
};

export type OrderInput = {
  lines: { productId: ProductId; quantity: number; unitPrice: number }[];
  pointAmount: number;
  /** 쿠폰을 쓰면 받은 쿠폰 id 와 화면이 계산한 할인액 (ADR 0028) */
  userCouponId?: string;
  couponDiscount?: number;
};

/** 고른 쿠폰 (받은 쿠폰 id, 할인액) */
export type ChosenCoupon = { id: string; discountAmount: number };

/** 화면에 보인 상품 (id·이름·화면 가격) */
export type ShownProduct = Pick<Product, "id" | "name" | "price">;

export function orderTotal(
  quantities: Record<ProductId, number>,
  products: readonly Pick<Product, "id" | "price">[],
): number {
  return products.reduce((sum, p) => sum + p.price * (quantities[p.id] ?? 0), 0);
}

type RawNumber = string | number | null | undefined;

function wholeNumber(raw: RawNumber): number | undefined {
  const text = String(raw ?? "").trim();
  if (text === "") {
    return 0;
  }
  if (!/^\d{1,9}$/.test(text)) {
    return undefined;
  }
  return Number(text);
}

/**
 * 폼 값 → 주문 요청. unitPrice 는 사용자가 화면에서 본 가격이다. 서버가 지금 가격과 비교해 다르면 409 (ADR 0016)
 */
export function toOrderInput(
  raw: {
    quantities: Record<ProductId, RawNumber>;
    pointAmount: RawNumber;
  },
  products: readonly ShownProduct[],
  coupon?: ChosenCoupon,
): { input: OrderInput; values: OrderFormValues } | { error: string; values: OrderFormValues } {
  const quantities: Record<ProductId, number> = {};
  let invalid: string | undefined;
  for (const p of products) {
    const q = wholeNumber(raw.quantities[p.id]);
    if (q === undefined || q > MAX_QUANTITY) {
      invalid ??= `${p.name} 수량은 0~${MAX_QUANTITY} 사이 정수로 입력해 주세요.`;
      quantities[p.id] = 0;
    } else {
      quantities[p.id] = q;
    }
  }
  const point = wholeNumber(raw.pointAmount);
  const values = { quantities, pointAmount: point ?? 0 };
  if (invalid) {
    return { error: invalid, values };
  }
  if (point === undefined) {
    return { error: "사용할 포인트는 0 이상 정수로 입력해 주세요.", values };
  }
  const lines = products
    .filter((p) => quantities[p.id] > 0)
    .map((p) => ({
      productId: p.id,
      quantity: quantities[p.id],
      unitPrice: p.price,
    }));
  if (lines.length === 0) {
    return { error: "주문할 상품의 수량을 입력해 주세요.", values };
  }
  const total = orderTotal(quantities, products);
  const discount = coupon?.discountAmount ?? 0;
  if (discount > total) {
    return { error: "쿠폰 할인이 주문 금액보다 많습니다.", values };
  }
  if (point > total - discount) {
    return {
      error: coupon
        ? "사용할 포인트가 쿠폰 할인 뒤 금액보다 많습니다."
        : "사용할 포인트가 주문 금액보다 많습니다.",
      values,
    };
  }
  const input: OrderInput = { lines, pointAmount: point };
  return {
    input: coupon ? { ...input, userCouponId: coupon.id, couponDiscount: discount } : input,
    values,
  };
}

export function isValidIdempotencyKey(key: string): boolean {
  return IDEMPOTENCY_KEY.test(key);
}

/** 수량 하나 (상세 화면 입력·주문 화면 ?quantity=) → 1 ~ MAX_QUANTITY 정수. 아니면 undefined */
export function parseQuantity(text: string): number | undefined {
  const t = text.trim();
  if (!/^\d{1,4}$/.test(t)) {
    return undefined;
  }
  const n = Number(t);
  return n >= 1 && n <= MAX_QUANTITY ? n : undefined;
}
