import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { act, fireEvent, render, screen, waitFor, within } from "@testing-library/react";
import { createMemoryRouter, RouterProvider } from "react-router";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";

import { HomePage } from "./home-page";

const TOTAL = 30;
const item = (n: number) => ({
  id: `01900000-0000-7000-8000-${String(n).padStart(12, "0")}`,
  name: `상품 ${n}`,
  description: "",
  price: 1_000,
  onSale: true,
  inStock: true,
});
const json = (body: unknown, status = 200) =>
  new Response(JSON.stringify(body), {
    status,
    headers: { "Content-Type": "application/json" },
  });

const BANNER = {
  id: "01900000-0000-7000-8005-000000000004",
  placement: "HOME_BANNER",
  title: "가입 쿠폰",
  description: "",
  linkPath: "/events",
  tone: "GREEN",
};

let nextPageStatus: number;
let searchGate: Promise<void> | undefined;
let router: ReturnType<typeof createMemoryRouter>;

function serve(input: RequestInfo | URL) {
  const url = new URL(String(input), "http://localhost");
  if (url.pathname === "/api/search/products") {
    const cursor = url.searchParams.get("cursor");
    const size = Number(url.searchParams.get("size"));
    if (cursor && nextPageStatus !== 200) {
      return Promise.resolve(json({ status: nextPageStatus }, nextPageStatus));
    }
    // 이어 읽는 사이 24번의 값이 바뀌어 다음 쪽으로 옮겨 간 경우: 두 쪽에 모두 온다
    const start = cursor === "after-24" ? size - 1 : 0;
    const items = Array.from({ length: TOTAL }, (_, i) => item(i + 1)).slice(start, start + size);
    return Promise.resolve(searchGate).then(() =>
      json({ items, total: TOTAL, nextCursor: cursor ? null : "after-24" }),
    );
  }
  if (url.pathname === "/api/posts") {
    return Promise.resolve(json([BANNER]));
  }
  return Promise.resolve(json([]));
}

const count = () =>
  within(screen.getByRole("list", { name: "상품 목록" })).getAllByRole("listitem").length;

beforeEach(() => {
  nextPageStatus = 200;
  searchGate = undefined;
  vi.stubGlobal("fetch", vi.fn(serve));
  router = createMemoryRouter([{ path: "/", element: <HomePage /> }]);
  render(
    <QueryClientProvider
      client={new QueryClient({ defaultOptions: { queries: { retry: false } } })}
    >
      <RouterProvider router={router} />
    </QueryClientProvider>,
  );
});

afterEach(() => vi.unstubAllGlobals());

describe("상품 더 보기", () => {
  it("다음 쪽을 이어 붙이고, 겹친 상품은 한 번만 보이며, 끝이면 버튼이 사라진다", async () => {
    fireEvent.click(await screen.findByRole("button", { name: "상품 더 보기" }));
    await screen.findByText("상품 30");
    expect(count()).toBe(TOTAL);
    expect(screen.queryByRole("button", { name: "상품 더 보기" })).not.toBeInTheDocument();
  });

  it("다음 쪽을 못 읽어도 앞서 읽은 상품은 남고 다시 누를 수 있다", async () => {
    nextPageStatus = 503;
    fireEvent.click(await screen.findByRole("button", { name: "상품 더 보기" }));
    expect(await screen.findByText(/더 불러오지 못했습니다/)).toBeInTheDocument();
    expect(count()).toBe(24);

    nextPageStatus = 200;
    fireEvent.click(screen.getByRole("button", { name: "상품 더 보기" }));
    await screen.findByText("상품 30");
    expect(count()).toBe(TOTAL);
  });
});

it("품절 제외를 고르면 배너와 앞의 목록을 둔 채 새 목록을 읽고, 검색하면 배너를 뺀다", async () => {
  await screen.findByText("상품 1");
  expect(await screen.findByRole("link", { name: /가입 쿠폰/ })).toBeInTheDocument();
  let open = () => {};
  searchGate = new Promise((resolve) => (open = resolve));
  fireEvent.click(screen.getByLabelText("품절 제외"));
  expect(await screen.findByRole("group", { name: "적용된 조건" })).toBeInTheDocument();
  expect(screen.getByRole("link", { name: /가입 쿠폰/ })).toBeInTheDocument();
  expect(count()).toBe(24);

  open();
  expect(await screen.findByText("검색 결과 30개")).toBeInTheDocument();
  await act(() => router.navigate("/?q=상품"));
  await waitFor(() =>
    expect(screen.queryByRole("link", { name: /가입 쿠폰/ })).not.toBeInTheDocument(),
  );
});
