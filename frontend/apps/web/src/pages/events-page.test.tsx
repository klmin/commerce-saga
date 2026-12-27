import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { browser } from "@commerce/bff/api";
import { fireEvent, render, screen, waitFor } from "@testing-library/react";
import { MemoryRouter } from "react-router";
import { afterEach, beforeEach, expect, it, vi } from "vitest";

import { SHOP_EVENTS } from "@/lib/events";

import { EventsPage } from "./events-page";

const [, everyone, firstCome] = SHOP_EVENTS;

let signedIn: boolean;
let remaining: number;
let claimed: string[];
let called: string[];

const json = (body: unknown) =>
  new Response(JSON.stringify(body), { headers: { "Content-Type": "application/json" } });

const claimable = (id: string, name: string, remainingQuantity: number) => ({
  id,
  name,
  discountAmount: 2_000,
  minOrderAmount: 20_000,
  remainingQuantity,
  issueEndsAt: "2028-01-01T00:00:00+09:00",
  expiresAt: "2028-02-01T00:00:00+09:00",
  claimed: claimed.includes(id),
});

function serve(input: string): Response {
  const { pathname } = new URL(input, "http://localhost");
  called.push(pathname);
  if (!signedIn) {
    return new Response("", { status: 401 });
  }
  if (pathname === "/api/me") {
    return json({ userId: everyone.coupon.id, nickname: "나", roles: ["USER"] });
  }
  if (pathname === "/api/coupons") {
    return json([
      claimable(everyone.coupon.id, "전 회원 감사 쿠폰", 1_000),
      claimable(firstCome.coupon.id, "선착순 100명 쿠폰", remaining),
    ]);
  }
  const id = pathname.split("/").at(-2)!;
  claimed.push(id);
  return json({
    id,
    couponId: id,
    name: "",
    discountAmount: 2_000,
    minOrderAmount: 20_000,
    expiresAt: "2028-02-01T00:00:00+09:00",
    status: "ISSUED",
    usedOrderId: null,
    issuedAt: "2026-12-27T00:00:00Z",
    usedAt: null,
  });
}

function open() {
  render(
    <QueryClientProvider
      client={new QueryClient({ defaultOptions: { queries: { retry: false } } })}
    >
      <MemoryRouter>
        <EventsPage />
      </MemoryRouter>
    </QueryClientProvider>,
  );
}

beforeEach(() => {
  signedIn = true;
  remaining = 7;
  claimed = [];
  called = [];
  vi.stubGlobal(
    "fetch",
    vi.fn((input: RequestInfo | URL) => Promise.resolve(serve(String(input)))),
  );
});

afterEach(() => {
  vi.useRealTimers();
  vi.restoreAllMocks();
  vi.unstubAllGlobals();
});

it("쿠폰을 받으면 받음으로 바뀌고, 선착순은 남은 수량을 보인다", async () => {
  open();
  const button = await screen.findByRole("button", { name: "전 회원 감사 쿠폰 받기" });
  expect(screen.getByText("남은 수량 7장")).toBeInTheDocument();
  expect(screen.getByText("새로 가입한 회원에게만 드립니다.")).toBeInTheDocument();

  fireEvent.click(button);
  await waitFor(() => expect(button).toHaveTextContent("받음"));
  expect(claimed).toEqual([everyone.coupon.id]);
});

it("선착순 쿠폰이 다 나가면 받을 수 없다", async () => {
  remaining = 0;
  open();
  const button = await screen.findByRole("button", { name: "선착순 100명 쿠폰 받기" });
  expect(button).toBeDisabled();
  expect(button).toHaveTextContent("모두 나감");
});

it("로그인하지 않아도 이벤트를 보고, 쿠폰은 읽지 않으며, 누르면 로그인한다", async () => {
  signedIn = false;
  const assign = vi.spyOn(browser, "assign").mockImplementation(() => {});
  open();
  expect(await screen.findByRole("button", { name: "가입하고 혜택 받기" })).toBeInTheDocument();
  expect(called).not.toContain("/api/coupons");

  fireEvent.click(screen.getAllByRole("button", { name: "로그인하고 쿠폰 받기" })[0]);
  expect(assign).toHaveBeenCalledOnce();
});

it("끝난 이벤트는 종료로 보이고 받을 수 없다", async () => {
  vi.useFakeTimers({ now: Date.parse(everyone.endsAt), toFake: ["Date"] });
  open();
  expect(await screen.findAllByText("종료")).toHaveLength(SHOP_EVENTS.length);
  expect(screen.queryByRole("button")).not.toBeInTheDocument();
});
