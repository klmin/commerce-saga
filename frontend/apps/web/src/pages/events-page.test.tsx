import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { browser } from "@commerce/bff/api";
import { ToastHost } from "@commerce/ui/toast";
import { fireEvent, render, screen, waitFor, within } from "@testing-library/react";
import { MemoryRouter } from "react-router";
import { afterEach, beforeEach, expect, it, vi } from "vitest";

import { EventsPage } from "./events-page";

const id = (n: number) => `01900000-0000-7000-8004-${String(n).padStart(12, "0")}`;
const EVERYONE = id(2);
const FIRST_COME = id(3);

const event = (n: number, title: string, remainingQuantity: number, signup = false) => ({
  id: id(n),
  placement: "EVENT",
  title,
  description: "",
  linkPath: null,
  tone: null,
  endsAt: "2028-01-01T00:00:00+09:00",
  coupon: { id: id(n), discountAmount: 2_000, minOrderAmount: 0, remainingQuantity, signup },
});

let signedIn: boolean;
let remaining: number;
let claimed: string[];
let called: string[];
let events: unknown[];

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
  if (pathname === "/api/posts") {
    return json(events);
  }
  if (!signedIn) {
    return new Response("", { status: 401 });
  }
  if (pathname === "/api/me") {
    return json({ userId: EVERYONE, nickname: "나", roles: ["USER"] });
  }
  if (pathname === "/api/coupons") {
    return json([
      claimable(EVERYONE, "전 회원 감사 쿠폰", 999_999),
      claimable(FIRST_COME, "선착순 100명 쿠폰", remaining),
    ]);
  }
  const id = pathname.split("/").at(-2)!;
  claimed.push(id);
  return json({
    id,
    couponId: id,
    name: "전 회원 감사 쿠폰",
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
        <ToastHost />
      </MemoryRouter>
    </QueryClientProvider>,
  );
}

beforeEach(() => {
  signedIn = true;
  remaining = 7;
  claimed = [];
  called = [];
  events = [
    event(1, "신규가입 혜택", 1_000_000, true),
    event(2, "전 회원 감사 쿠폰", 999_999),
    event(3, "선착순 100명 쿠폰", remaining),
    {
      id: id(4),
      placement: "HOME_BANNER",
      title: "배너",
      description: "",
      linkPath: "/events",
      tone: "BLUE",
      endsAt: "2028-01-01T00:00:00+09:00",
      coupon: null,
    },
  ];
  vi.stubGlobal(
    "fetch",
    vi.fn((input: RequestInfo | URL) => Promise.resolve(serve(String(input)))),
  );
});

afterEach(() => {
  vi.restoreAllMocks();
  vi.unstubAllGlobals();
});

it("쿠폰을 받으면 받음으로 바뀌고, 선착순은 남은 수량을 보인다", async () => {
  open();
  const button = await screen.findByRole("button", { name: "전 회원 감사 쿠폰 받기" });
  expect(screen.getAllByText(/남은 수량/)).toHaveLength(1);
  expect(screen.getByText("남은 수량 7장")).toBeInTheDocument();
  expect(screen.getAllByText("받으면 2028년 1월 31일까지 사용")).toHaveLength(2);
  expect(screen.queryByText("배너")).not.toBeInTheDocument();
  expect(screen.getByText("새로 가입한 회원에게만 드립니다.")).toBeInTheDocument();

  fireEvent.click(button);
  await waitFor(() => expect(button).toHaveTextContent("받음"));
  expect(claimed).toEqual([EVERYONE]);
  const toast = within(screen.getByRole("region", { name: /^알림/ }));
  expect(
    toast.getByText("전 회원 감사 쿠폰을 받았습니다. 2028년 1월 31일까지 쓸 수 있습니다."),
  ).toBeInTheDocument();
  expect(toast.getByRole("link", { name: "쿠폰함 보기" })).toHaveAttribute("href", "/coupons");

  fireEvent.click(toast.getByRole("button", { name: "알림 닫기" }));
  expect(toast.queryByText(/쿠폰을 받았습니다/)).not.toBeInTheDocument();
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

it("진행 중인 이벤트가 없으면 없다고 알린다", async () => {
  events = [];
  open();
  expect(await screen.findByText("지금 진행 중인 이벤트가 없습니다.")).toBeInTheDocument();
});
