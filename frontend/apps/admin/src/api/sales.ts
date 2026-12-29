import { api } from "@commerce/bff/api";
import { z } from "zod";

import { isProductId } from "./admin";

// 매출 통계 (order-service /admin/sales, ADR 0049). 금액은 쿠폰·포인트를 뺀 결제 금액, 환불은 취소가 끝난 날로 센다

export const PERIODS = ["LAST_30_DAYS", "ALL"] as const;

export type Period = (typeof PERIODS)[number];

export const PERIOD_LABEL: Record<Period, string> = { LAST_30_DAYS: "최근 30일", ALL: "전체 기간" };

/** ?period= . 모르는 값이면 최근 30일 */
export function periodOf(raw: string | null): Period {
  return PERIODS.find((p) => p === raw) ?? "LAST_30_DAYS";
}

const amounts = z.object({ paid: z.number().int(), refunded: z.number().int() });

const orderSales = amounts.extend({ orders: z.number().int() });

const unitSales = amounts.extend({ sold: z.number().int(), returned: z.number().int() });

const lastOrderedAt = z.string().nullable();

const overview = z.object({
  total: orderSales,
  days: z.array(orderSales.extend({ date: z.string(), buyers: z.number().int() })).nonempty(),
});

const customerSales = orderSales.extend({ userId: z.string(), lastOrderedAt });

const productSales = unitSales.extend({ productId: z.string() });

const buyer = unitSales.extend({ userId: z.string(), lastOrderedAt });

const page = <T extends z.ZodType>(item: T) =>
  z.object({ items: z.array(item), hasNext: z.boolean() });

const customerOrder = z.object({
  orderId: z.string(),
  status: z.string(),
  totalAmount: z.number().int(),
  pointAmount: z.number().int(),
  couponDiscount: z.number().int(),
  paidAmount: z.number().int(),
  awaitingPayment: z.boolean(),
  createdAt: z.string(),
  lines: z.array(
    z.object({
      productId: z.string(),
      quantity: z.number().int(),
      unitPrice: z.number().int(),
      cancelled: z.boolean(),
    }),
  ),
});

export type OrderSales = z.infer<typeof orderSales>;
export type SalesOverview = z.infer<typeof overview>;
export type CustomerSales = z.infer<typeof customerSales>;
export type ProductSales = z.infer<typeof productSales>;
export type CustomerOrder = z.infer<typeof customerOrder>;

/** 순매출 = 결제 - 환불 */
export function net({ paid, refunded }: z.infer<typeof amounts>): number {
  return paid - refunded;
}

export function sum(days: readonly OrderSales[]): OrderSales {
  return days.reduce(
    (a, b) => ({
      orders: a.orders + b.orders,
      paid: a.paid + b.paid,
      refunded: a.refunded + b.refunded,
    }),
    { orders: 0, paid: 0, refunded: 0 },
  );
}

/** 최근 30일(마지막이 오늘, 한국 시간)과 지금까지의 합계 */
export async function getSales(): Promise<SalesOverview> {
  return overview.parse(await api<unknown>("/api/admin/sales"));
}

const pageQuery = (period: Period, pageNo: number, size: number) =>
  `period=${period}&page=${pageNo}&size=${size}`;

/** 회원별, 순매출이 많은 순서 */
export async function customerSalesPage(period: Period, pageNo: number, size: number) {
  return page(customerSales).parse(
    await api<unknown>(`/api/admin/sales/customers?${pageQuery(period, pageNo, size)}`),
  );
}

/** 상품별, 순매출이 많은 순서. 팔린 적이 있는 상품만 */
export async function productSalesPage(period: Period, pageNo: number, size: number) {
  return page(productSales).parse(
    await api<unknown>(`/api/admin/sales/products?${pageQuery(period, pageNo, size)}`),
  );
}

/** 상품 하나의 최근 30일 */
export async function productSalesDays(productId: string) {
  const days = z.object({ days: z.array(unitSales.extend({ date: z.string() })).nonempty() });
  return days.parse(
    await api<unknown>(`/api/admin/sales/products/${encodeURIComponent(productId)}/days`),
  ).days;
}

/** 그 상품을 산 회원, 순매출이 많은 순서 */
export async function buyersPage(productId: string, period: Period, pageNo: number, size: number) {
  return page(buyer).parse(
    await api<unknown>(
      `/api/admin/sales/products/${encodeURIComponent(productId)}/buyers?${pageQuery(period, pageNo, size)}`,
    ),
  );
}

export const CUSTOMER_ORDERS_SIZE = 10;

/** 회원 한 명의 주문 (최신순). before 는 앞 쪽의 마지막 주문 id */
export async function customerOrders(
  userId: string,
  before: string | null,
): Promise<CustomerOrder[]> {
  const cursor = before ? `&before=${encodeURIComponent(before)}` : "";
  return z
    .array(customerOrder)
    .parse(
      await api<unknown>(
        `/api/admin/sales/customers/${encodeURIComponent(userId)}/orders?size=${CUSTOMER_ORDERS_SIZE}${cursor}`,
      ),
    );
}

// 소셜로만 가입한 회원은 아이디가 없다
const member = z.object({ loginId: z.string().nullable(), nickname: z.string() });

/** 회원 id → 아이디·닉네임 (auth-service). 없는 회원은 빠진다. 한 번에 100명까지라 한 쪽(20명)씩 부른다 */
async function members(userIds: readonly string[]) {
  return Object.entries(
    z
      .record(z.string(), member)
      .parse(await api<unknown>(`/api/admin/users?ids=${userIds.join(",")}`)),
  );
}

/** 회원 id → 아이디. 닉네임은 겹칠 수 있어 회원을 가리지 못한다. 아이디가 없으면 닉네임에 소셜 가입임을 붙인다 */
export async function loginIds(userIds: readonly string[]): Promise<Record<string, string>> {
  return Object.fromEntries(
    (await members(userIds)).map(([id, m]) => [id, m.loginId ?? `${m.nickname} (소셜)`]),
  );
}

/** 회원 id → 닉네임. 쇼핑 화면에 보이는 이름과 맞춰 볼 때 */
export async function nicknames(userIds: readonly string[]): Promise<Record<string, string>> {
  return Object.fromEntries((await members(userIds)).map(([id, m]) => [id, m.nickname]));
}

/** 여러 건 조회 한 번의 최대 id 수 (product-service GetProductUseCase.MAX_IDS) */
const MAX_PRODUCT_IDS = 50;

/** 상품 id → 지금 이름 (판매 중지 포함) */
export async function productNames(productIds: readonly string[]): Promise<Record<string, string>> {
  const ids = productIds.filter(isProductId);
  const products = z.object({ items: z.array(z.object({ id: z.string(), name: z.string() })) });
  const chunks = Array.from({ length: Math.ceil(ids.length / MAX_PRODUCT_IDS) }, (_, i) =>
    ids.slice(i * MAX_PRODUCT_IDS, (i + 1) * MAX_PRODUCT_IDS),
  );
  const found = await Promise.all(
    chunks.map(async (chunk) =>
      products.parse(await api<unknown>(`/api/products?ids=${chunk.join(",")}`)),
    ),
  );
  return Object.fromEntries(found.flatMap(({ items }) => items.map((p) => [p.id, p.name])));
}
