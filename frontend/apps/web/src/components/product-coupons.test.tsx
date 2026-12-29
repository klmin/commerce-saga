import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { fireEvent, render, screen, waitFor } from "@testing-library/react";
import { MemoryRouter } from "react-router";
import { afterEach, beforeEach, expect, it, vi } from "vitest";

import { ProductCoupons } from "./product-coupons";

const id = (n: number) => `01900000-0000-7000-8004-${String(n).padStart(12, "0")}`;
const END = "2099-01-01T00:00:00Z";

let signedIn: boolean;
let claimed: string[];

const json = (body: unknown) =>
  new Response(JSON.stringify(body), { headers: { "Content-Type": "application/json" } });

const event = (n: number, discountAmount: number, remainingQuantity: number, signup = false) => ({
  id: id(n),
  placement: "EVENT",
  title: `이벤트 ${n}`,
  description: "",
  endsAt: END,
  coupon: { id: id(n), discountAmount, minOrderAmount: 0, remainingQuantity, signup },
});

function serve(input: string): Response {
  const { pathname } = new URL(input, "http://localhost");
  if (pathname === "/api/posts") {
    return json([event(1, 5_000, 10, true), event(2, 2_000, 10), event(3, 9_000, 0)]);
  }
  if (!signedIn) {
    return new Response("", { status: 401 });
  }
  if (pathname === "/api/me") {
    return json({ userId: id(9), nickname: "나", roles: ["USER"] });
  }
  const coupon = (n: number, remainingQuantity: number) => ({
    id: id(n),
    name: `쿠폰 ${n}`,
    discountAmount: 2_000,
    minOrderAmount: 20_000,
    remainingQuantity,
    issueEndsAt: END,
    expiresAt: END,
    claimed: claimed.includes(id(n)),
  });
  if (pathname === "/api/coupons") {
    return json([coupon(2, 10), coupon(3, 0)]);
  }
  claimed.push(pathname.split("/").at(-2)!);
  return json({
    ...coupon(2, 9),
    couponId: id(2),
    status: "ISSUED",
    usedOrderId: null,
    issuedAt: END,
    usedAt: null,
  });
}

function open() {
  render(
    <QueryClientProvider
      client={new QueryClient({ defaultOptions: { queries: { retry: false } } })}
    >
      <MemoryRouter>
        <ProductCoupons />
      </MemoryRouter>
    </QueryClientProvider>,
  );
}

beforeEach(() => {
  signedIn = true;
  claimed = [];
  vi.stubGlobal(
    "fetch",
    vi.fn((input: RequestInfo | URL) => Promise.resolve(serve(String(input)))),
  );
});

afterEach(() => vi.unstubAllGlobals());

it("회원에게 다 나간 쿠폰은 보이지 않고, 받은 쿠폰은 받음으로 남는다", async () => {
  open();
  const button = await screen.findByRole("button", { name: "쿠폰 2 받기" });
  expect(screen.getByText("2,000원 할인 · 20,000원 이상 주문")).toBeInTheDocument();
  expect(screen.queryByText("쿠폰 3")).not.toBeInTheDocument();

  fireEvent.click(button);
  await waitFor(() => expect(button).toHaveTextContent("받음"));
  expect(button).toBeDisabled();
  expect(screen.getByText("쿠폰 2")).toBeInTheDocument();
  expect(claimed).toEqual([id(2)]);
});

it("로그인 전에는 남아 있는 가장 큰 할인을 알리고 이벤트로 보낸다", async () => {
  signedIn = false;
  open();
  expect(
    await screen.findByRole("link", { name: "최대 5,000원 할인 쿠폰 받기 →" }),
  ).toHaveAttribute("href", "/events");
});
