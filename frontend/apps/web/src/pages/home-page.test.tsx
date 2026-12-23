import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { fireEvent, render, screen, within } from "@testing-library/react";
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

let nextPageStatus: number;

function serve(input: RequestInfo | URL) {
  const url = new URL(String(input), "http://localhost");
  if (url.pathname === "/api/search/products") {
    const page = Number(url.searchParams.get("page") ?? 0);
    const size = Number(url.searchParams.get("size"));
    if (page > 0 && nextPageStatus !== 200) {
      return Promise.resolve(json({ status: nextPageStatus }, nextPageStatus));
    }
    // 이어 읽는 사이 앞에 상품이 하나 끼어 다음 쪽이 한 칸 밀린 경우: 24번이 두 쪽에 모두 온다
    const start = page * size - (page > 0 ? 1 : 0);
    const items = Array.from({ length: TOTAL }, (_, i) => item(i + 1)).slice(start, start + size);
    return Promise.resolve(json({ items, total: TOTAL }));
  }
  return Promise.resolve(json([]));
}

const count = () =>
  within(screen.getByRole("list", { name: "상품 목록" })).getAllByRole("listitem").length;

beforeEach(() => {
  nextPageStatus = 200;
  vi.stubGlobal("fetch", vi.fn(serve));
  const router = createMemoryRouter([{ path: "/", element: <HomePage /> }]);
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
