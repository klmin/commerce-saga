import { browser } from "@commerce/bff/api";
import { QueryClientProvider } from "@tanstack/react-query";
import { act, cleanup, fireEvent, render, screen, waitFor, within } from "@testing-library/react";
import { RouterProvider } from "react-router";
import { afterEach, beforeEach, expect, it, vi } from "vitest";

const PRODUCT = {
  id: "01900000-0000-7000-8000-000000000002",
  name: "무선 마우스",
  description: "",
  price: 1_000,
  onSale: true,
  inStock: true,
};
const OTHER = { ...PRODUCT, id: "01900000-0000-7000-8000-000000000003", name: "USB-C 허브" };
const PRIVATE = /^\/api\/(me|cart|points|notifications|wishes|reviews\/me)/;

let called: string[];
let available: number;
let meStatus: number;
let reviewsDown: boolean;

const json = (body: unknown) =>
  new Response(JSON.stringify(body), { headers: { "Content-Type": "application/json" } });

function serve(input: RequestInfo | URL) {
  const { pathname } = new URL(String(input), "http://localhost");
  called.push(pathname);
  if (pathname === "/api/search/products") {
    return json({ items: [PRODUCT], total: 1 });
  }
  if (reviewsDown && /^\/api\/(reviews|users)/.test(pathname)) {
    return new Response("", { status: 401 });
  }
  if (pathname === "/api/reviews") {
    const none = { average: 0, ratings: 0, reviews: 0, counts: [0, 0, 0, 0, 0] };
    return json({ rating: { productId: PRODUCT.id, ...none }, items: [], hasNext: false });
  }
  if (pathname === "/api/reviews/ratings") {
    return json([]);
  }
  if (pathname === "/api/products/categories") {
    return json([]);
  }
  if (pathname === "/api/products") {
    return json({ items: [PRODUCT] });
  }
  if (pathname === `/api/products/${PRODUCT.id}/detail`) {
    return json({ body: "조용한 버튼", specs: [] });
  }
  if (pathname === `/api/products/${OTHER.id}`) {
    return json(OTHER);
  }
  if (pathname.startsWith("/api/products/")) {
    return json(PRODUCT);
  }
  if (pathname.startsWith("/api/stocks/")) {
    return json({ productId: PRODUCT.id, available, reserved: 0 });
  }
  return new Response("", { status: pathname === "/api/me" ? meStatus : 401 });
}

async function open(path: string) {
  window.history.replaceState(null, "", path);
  const { queryClient, router } = await import("@/app");
  render(
    <QueryClientProvider client={queryClient}>
      <RouterProvider router={router} />
    </QueryClientProvider>,
  );
}

let assign: ReturnType<typeof vi.spyOn>;
let replace: ReturnType<typeof vi.spyOn>;

beforeEach(async () => {
  called = [];
  available = 5;
  meStatus = 401;
  reviewsDown = false;
  localStorage.clear();
  document.head.innerHTML = '<base href="/">';
  vi.resetModules();
  vi.stubGlobal(
    "fetch",
    vi.fn((input: RequestInfo | URL) => Promise.resolve(serve(input))),
  );
  // 모듈을 새로 읽으므로 화면이 쓰는 것과 같은 browser 를 바꾼다
  const { browser: current } = (await import("@commerce/bff/api")) as { browser: typeof browser };
  assign = vi.spyOn(current, "assign").mockImplementation(() => {});
  replace = vi.spyOn(current, "replace").mockImplementation(() => {});
});

afterEach(() => {
  cleanup();
  vi.restoreAllMocks();
  vi.unstubAllGlobals();
  document.head.innerHTML = "";
  window.history.replaceState(null, "", "/");
});

const login = (returnTo: string) =>
  `/oauth2/authorization/auto?return_to=${encodeURIComponent(returnTo)}`;

it("홈은 로그인하지 않아도 상품이 보이고, 내 정보는 읽지 않는다", async () => {
  await open("/?q=마우스");
  expect(await screen.findByRole("button", { name: "무선 마우스 장바구니 담기" })).toBeEnabled();
  expect(screen.queryByText("내 포인트")).not.toBeInTheDocument();
  expect(called.filter((path) => PRIVATE.test(path))).toEqual(["/api/me"]);
  // 방문 기록(ADR 0048)은 한 번, 거절(401)돼도 로그인으로 보내지 않는다
  expect(called.filter((path) => path === "/api/visits")).toHaveLength(1);
  expect(assign).not.toHaveBeenCalled();
  expect(replace).not.toHaveBeenCalled();

  fireEvent.click(screen.getByRole("button", { name: "로그인 / 회원가입" }));
  expect(assign).toHaveBeenCalledWith(login(window.location.pathname + window.location.search));
});

it.each([
  ["담기", 5, "장바구니 담기"],
  ["찜", 5, "무선 마우스 찜"],
  ["리뷰 쓰기", 5, "로그인하고 리뷰 쓰기"],
  ["재입고 알림", 0, "재입고 알림 신청"],
])("상세에서 %s 를 누르면 로그인하고 그 상품으로 돌아온다", async (_, stock, button) => {
  available = stock;
  await open(`/products/${PRODUCT.id}`);
  fireEvent.click(await screen.findByRole("button", { name: button }));
  expect(assign).toHaveBeenCalledExactlyOnceWith(login(`/products/${PRODUCT.id}`));
  expect(called.filter((path) => PRIVATE.test(path))).toEqual(["/api/me"]);
});

it.each(["/", `/products/${PRODUCT.id}`])(
  "평점·리뷰가 401 이어도 %s 는 그대로 보이고 로그인으로 보내지 않는다",
  async (path) => {
    reviewsDown = true;
    await open(path);
    expect(await screen.findByRole("button", { name: /장바구니 담기$/ })).toBeEnabled();
    await waitFor(() => expect(called.some((p) => p.startsWith("/api/reviews"))).toBe(true));
    // 실패한 조회의 재시도까지 지나도 화면이 넘어가지 않는다
    await new Promise((resolve) => setTimeout(resolve, 1_500));
    expect(screen.getByRole("button", { name: /장바구니 담기$/ })).toBeInTheDocument();
    expect(assign).not.toHaveBeenCalled();
    expect(replace).not.toHaveBeenCalled();
  },
);

it("본 상품은 홈의 최근 본 상품에 모이고, 모두 지우면 사라진다", async () => {
  await open(`/products/${PRODUCT.id}`);
  await screen.findByRole("heading", { level: 1, name: PRODUCT.name });
  // 지금 보고 있는 상품은 그 화면에서 빼고 보인다
  expect(screen.queryByText("최근 본 상품")).not.toBeInTheDocument();

  fireEvent.click(screen.getByRole("link", { name: "← 상품 목록" }));
  const recent = await screen.findByRole("list", { name: "최근 본 상품" });
  expect(await within(recent).findByRole("link", { name: /무선 마우스/ })).toHaveAttribute(
    "href",
    `/products/${PRODUCT.id}`,
  );
  fireEvent.click(screen.getByRole("button", { name: "모두 지우기" }));
  expect(screen.queryByText("최근 본 상품")).not.toBeInTheDocument();
  expect(called.filter((path) => PRIVATE.test(path))).toEqual(["/api/me"]);
});

it("검색하다 상품을 보고 상품 목록을 누르면 그 검색 결과로 돌아간다", async () => {
  await open("/?q=마우스&sort=price-asc");
  const list = await screen.findByRole("list", { name: "상품 목록" });
  const search = window.location.search;
  fireEvent.click(await within(list).findByRole("link", { name: PRODUCT.name }));
  await screen.findByRole("heading", { level: 1, name: PRODUCT.name });
  fireEvent.click(screen.getByRole("link", { name: "← 상품 목록" }));
  await waitFor(() => expect(window.location.pathname).toBe("/"));
  expect(window.location.search).toBe(search);
});

it("다른 상품으로 넘어가면 앞 상품에서 고른 수량이 남지 않는다", async () => {
  await open(`/products/${PRODUCT.id}`);
  const { router } = await import("@/app");
  await screen.findByRole("heading", { level: 1, name: PRODUCT.name });
  await act(() => router.navigate(`/products/${OTHER.id}`));
  await screen.findByRole("heading", { level: 1, name: OTHER.name });
  fireEvent.change(screen.getByLabelText("수량"), { target: { value: "7" } });
  // 이미 읽은 상품이라 불러오는 화면 없이 바로 바뀐다
  await act(() => router.navigate(`/products/${PRODUCT.id}`));
  await screen.findByRole("heading", { level: 1, name: PRODUCT.name });
  expect(screen.getByLabelText("수량")).toHaveValue("1");
});

it("바로 주문은 고른 수량의 주문 화면으로 돌아오게 로그인한다", async () => {
  await open(`/products/${PRODUCT.id}`);
  fireEvent.change(await screen.findByLabelText("수량"), { target: { value: "3" } });
  const order = screen.getByRole("button", { name: "바로 주문" });
  await waitFor(() => expect(order).toBeEnabled());
  fireEvent.click(order);
  await waitFor(() =>
    expect(replace).toHaveBeenCalledWith(login(`/orders/new?productId=${PRODUCT.id}&quantity=3`)),
  );
});

it.each(["/wishes", "/cart", "/orders", "/points", "/notifications"])(
  "%s 는 화면을 보이지 않고 바로 로그인으로 보낸다",
  async (path) => {
    await open(path);
    await waitFor(() => expect(replace).toHaveBeenCalledWith(login(path)));
    expect(screen.queryByRole("banner")).not.toBeInTheDocument();
    expect(called).toEqual(["/api/me"]);
  },
);

it("로그인 확인이 실패해도 상품은 보이고 로그인으로 보내지 않는다. 헤더에서 다시 확인한다", async () => {
  meStatus = 400;
  await open("/");
  const retry = await screen.findByRole("button", { name: "로그인 확인 다시 시도" });
  expect(await screen.findByRole("list", { name: "상품 목록" })).toBeInTheDocument();
  expect(called.filter((path) => PRIVATE.test(path))).toEqual(["/api/me"]);
  expect(assign).not.toHaveBeenCalled();
  expect(replace).not.toHaveBeenCalled();

  meStatus = 401;
  fireEvent.click(retry);
  expect(await screen.findByRole("button", { name: "로그인 / 회원가입" })).toBeInTheDocument();
});

it("로그인이 실패해 돌아오면 안내를 보이고 자동으로 다시 가지 않는다", async () => {
  await open("/?login_error");
  expect(await screen.findByRole("alert")).toHaveTextContent("로그인하지 못했습니다");
  expect(await screen.findByRole("list", { name: "상품 목록" })).toBeInTheDocument();
  expect(replace).not.toHaveBeenCalled();
  fireEvent.click(screen.getByRole("button", { name: "다시 로그인" }));
  expect(assign).toHaveBeenCalledWith(login("/"));
});
