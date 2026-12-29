import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { render, screen, waitFor, within } from "@testing-library/react";
import { createMemoryRouter, RouterProvider } from "react-router";
import { afterEach, expect, it, vi } from "vitest";

import { Today } from "@/components/today";

import { CustomerPage, CustomersPage, ProductStatsPage } from "./stats-detail-pages";
import { StatsPage } from "./stats-page";

const USER = "01900000-0000-7000-8001-0000000000aa";
const PRODUCT = "01900000-0000-7000-8000-000000000001";

const overview = {
  total: { orders: 12, paid: 120_000, refunded: 20_000 },
  days: [
    { date: "2026-12-24", buyers: 1, orders: 2, paid: 30_000, refunded: 0 },
    { date: "2026-12-25", buyers: 1, orders: 1, paid: 10_000, refunded: 15_000 },
  ],
};
const customers = {
  items: [
    {
      userId: USER,
      orders: 3,
      paid: 30_000,
      refunded: 5_000,
      lastOrderedAt: "2026-12-24T15:30:00Z",
    },
  ],
  hasNext: true,
};
const products = {
  items: [{ productId: PRODUCT, sold: 3, returned: 1, paid: 30_000, refunded: 10_000 }],
  hasNext: false,
};

/** 경로 앞부분 → 응답 본문. 없으면 500 */
function open(path: string, bodies: Record<string, unknown>) {
  const requests: string[] = [];
  vi.stubGlobal(
    "fetch",
    vi.fn((input: string) => {
      requests.push(input);
      const key = Object.keys(bodies).find((prefix) => input.startsWith(prefix));
      return Promise.resolve(
        key ? new Response(JSON.stringify(bodies[key])) : new Response("", { status: 500 }),
      );
    }),
  );
  const router = createMemoryRouter(
    [
      { path: "/", element: <Today /> },
      { path: "/stats", element: <StatsPage /> },
      { path: "/stats/customers", element: <CustomersPage /> },
      { path: "/stats/customers/:userId", element: <CustomerPage /> },
      { path: "/stats/products/:productId", element: <ProductStatsPage /> },
    ],
    { initialEntries: [path] },
  );
  render(
    <QueryClientProvider
      client={new QueryClient({ defaultOptions: { queries: { retry: false } } })}
    >
      <RouterProvider router={router} />
    </QueryClientProvider>,
  );
  return requests;
}

afterEach(() => vi.unstubAllGlobals());

it("매출은 결제에서 환불을 뺀 금액이고 환불이 더 많은 날은 0보다 작다", async () => {
  open("/stats", {
    "/api/admin/sales/customers": customers,
    "/api/admin/sales/products": products,
    "/api/admin/sales": overview,
    "/api/admin/users": { [USER]: { loginId: "buyer1", nickname: "단골" } },
    "/api/products": { items: [{ id: PRODUCT, name: "무선 키보드" }] },
  });
  expect(await screen.findByTestId("sales-today")).toHaveTextContent("-5,000원");
  expect(screen.getByTestId("sales-yesterday")).toHaveTextContent("30,000원");
  expect(screen.getByTestId("sales-month")).toHaveTextContent("25,000원");
  expect(screen.getByTestId("sales-total")).toHaveTextContent("100,000원");
  expect(screen.getByText(/테스트 결제 기준/)).toBeInTheDocument();

  const customer = await screen.findByRole("link", { name: /buyer1/ });
  expect(customer).toHaveAttribute("href", `/stats/customers/${USER}`);
  expect(customer).toHaveTextContent("주문 3건 · 결제 30,000원 · 환불 5,000원");
  // 한국 시간으로는 25일
  expect(customer).toHaveTextContent("마지막 주문 2026. 12. 25.");
  expect(customer).toHaveTextContent("25,000원");
  const product = await screen.findByRole("link", { name: /무선 키보드/ });
  expect(product).toHaveTextContent("3개 판매 · 1개 취소");
  expect(product).toHaveTextContent("20,000원");
});

it("구매 전환율은 구매자를 방문자로 나누고, 방문 기록이 없는 날은 빼고 센다", async () => {
  open("/stats", {
    "/api/admin/visitors": {
      days: [
        { date: "2026-12-24", visitors: 0 },
        { date: "2026-12-25", visitors: 40 },
      ],
    },
    "/api/admin/sales": overview,
  });
  expect(await screen.findByTestId("conversion-today")).toHaveTextContent("2.5%");
  expect(screen.getByTestId("conversion-yesterday")).toHaveTextContent("-");
  expect(screen.getByTestId("conversion-month")).toHaveTextContent("2.5%");
  expect(screen.getAllByText("방문 40명 · 구매 1명")).toHaveLength(2);
});

it("방문자를 못 읽으면 전환율 자리에만 오류가 보인다", async () => {
  open("/stats", { "/api/admin/sales": overview });
  expect(await screen.findByTestId("sales-today")).toBeInTheDocument();
  await waitFor(() => expect(screen.getAllByRole("button", { name: /다시/ }).length).toBe(4));
  expect(screen.queryByTestId("conversion-today")).not.toBeInTheDocument();
});

it("이름을 못 읽어도 매출은 보이고 이름 자리에 짧은 번호가 나온다", async () => {
  open("/stats/customers", { "/api/admin/sales/customers": customers });
  expect(await screen.findByRole("link", { name: /회원 #000000aa/ })).toBeInTheDocument();
});

it("소셜로만 가입해 아이디가 없는 회원은 닉네임으로 보인다", async () => {
  open("/stats/customers", {
    "/api/admin/sales/customers": customers,
    "/api/admin/users": { [USER]: { loginId: null, nickname: "단골" } },
  });
  expect(await screen.findByRole("link", { name: /단골 \(소셜\)/ })).toBeInTheDocument();
});

it("기간과 쪽을 주소로 고르고 기간을 바꾸면 첫 쪽부터 본다", async () => {
  const requests = open("/stats/customers?period=ALL&page=2", {
    "/api/admin/sales/customers": customers,
  });
  expect(await screen.findByRole("link", { name: "다음" })).toHaveAttribute(
    "href",
    "/stats/customers?period=ALL&page=3",
  );
  expect(requests).toContain("/api/admin/sales/customers?period=ALL&page=2&size=20");
  const periods = screen.getByRole("navigation", { name: "기간" });
  expect(within(periods).getByRole("link", { name: "최근 30일" })).toHaveAttribute(
    "href",
    "/stats/customers?period=LAST_30_DAYS",
  );
});

it("회원의 주문마다 산 물품과 취소한 물품이 보인다", async () => {
  open(`/stats/customers/${USER}`, {
    [`/api/admin/sales/customers/${USER}/orders`]: [
      {
        orderId: "01900000-0000-7000-8002-000000000001",
        status: "COMPLETED",
        totalAmount: 30_000,
        pointAmount: 1_000,
        couponDiscount: 2_000,
        paidAmount: 27_000,
        awaitingPayment: false,
        createdAt: "2026-12-25T00:00:00Z",
        lines: [
          { productId: PRODUCT, quantity: 2, unitPrice: 10_000, cancelled: false },
          {
            productId: "01900000-0000-7000-8000-000000000002",
            quantity: 1,
            unitPrice: 10_000,
            cancelled: true,
          },
        ],
      },
      {
        orderId: "01900000-0000-7000-8002-000000000002",
        status: "PENDING",
        totalAmount: 10_000,
        pointAmount: 0,
        couponDiscount: 0,
        paidAmount: 10_000,
        awaitingPayment: true,
        createdAt: "2026-12-24T00:00:00Z",
        lines: [],
      },
    ],
    "/api/admin/users": { [USER]: { loginId: "buyer1", nickname: "단골" } },
    "/api/products": { items: [{ id: PRODUCT, name: "무선 키보드" }] },
  });
  expect(await screen.findByText("buyer1 님의 주문")).toBeInTheDocument();
  const order = within(screen.getByRole("list", { name: "주문" })).getAllByRole("listitem")[0];
  expect(await within(order).findByRole("link", { name: "무선 키보드" })).toBeInTheDocument();
  expect(order).toHaveTextContent("쿠폰 -2,000원 · 포인트 -1,000원");
  expect(order).toHaveTextContent("결제 27,000원");
  expect(within(order).getByText("취소됨")).toBeInTheDocument();
  // 완료되지 않은 주문은 결제한 것처럼 보이지 않는다
  const waiting = screen.getByText(/· 결제 대기$/).closest("li");
  expect(waiting).toHaveTextContent("주문 금액 10,000원");
});

it("물품 하나의 날짜별 판매와 산 회원이 보인다", async () => {
  open(`/stats/products/${PRODUCT}`, {
    [`/api/admin/sales/products/${PRODUCT}/days`]: {
      days: [{ date: "2026-12-25", sold: 3, returned: 0, paid: 30_000, refunded: 0 }],
    },
    [`/api/admin/sales/products/${PRODUCT}/buyers`]: {
      items: [
        { userId: USER, sold: 3, returned: 0, paid: 30_000, refunded: 0, lastOrderedAt: null },
      ],
      hasNext: false,
    },
    "/api/admin/users": { [USER]: { loginId: "buyer1", nickname: "단골" } },
    "/api/products": { items: [{ id: PRODUCT, name: "무선 키보드" }] },
  });
  expect(await screen.findByText("12월 25일 3개")).toBeInTheDocument();
  expect(screen.getByText("12월 25일 30,000원")).toBeInTheDocument();
  expect(await screen.findByRole("link", { name: /buyer1/ })).toHaveTextContent("3개 구매");
});

it("홈의 오늘 숫자는 하나를 못 읽어도 나머지가 보인다", async () => {
  open("/", { "/api/admin/sales": overview });
  expect(await screen.findByText("-5,000원")).toBeInTheDocument();
  expect(screen.getByTestId("today-orders")).toHaveTextContent("1건");
  expect(await screen.findByText("읽지 못함")).toBeInTheDocument();
});
