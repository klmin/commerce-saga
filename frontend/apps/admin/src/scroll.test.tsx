import { act, fireEvent, render, screen } from "@testing-library/react";
import { QueryClientProvider } from "@tanstack/react-query";
import { RouterProvider } from "react-router";
import { afterEach, beforeEach, expect, it, vi } from "vitest";

const PRODUCT = "01900000-0000-7000-8000-000000000001";
const ADMIN = {
  userId: "01900000-0000-7000-8001-000000000100",
  nickname: "관리자",
  roles: ["ADMIN", "USER"],
};

const scrollTo = vi.fn((_x: number, y: number) => vi.stubGlobal("scrollY", y));

beforeEach(() => {
  vi.stubGlobal("scrollTo", scrollTo);
  vi.stubGlobal("scrollY", 0);
  vi.stubGlobal("fetch", (input: string) => {
    if (input.startsWith("/api/me")) {
      return Promise.resolve(Response.json(ADMIN));
    }
    if (input.includes("/buyers")) {
      return Promise.resolve(Response.json({ items: [], hasNext: true }));
    }
    return Promise.resolve(new Response("", { status: 500 }));
  });
});

afterEach(() => vi.unstubAllGlobals());

it("메뉴를 바꾸면 맨 위부터, 뒤로 가면 보던 자리부터 보이고, 아래쪽 목록의 쪽을 넘기면 자리를 지킨다", async () => {
  const { queryClient, router } = await import("./app");
  render(
    <QueryClientProvider client={queryClient}>
      <RouterProvider router={router} />
    </QueryClientProvider>,
  );
  const menu = await screen.findByRole("link", { name: "상품 관리" });

  scrollTo(0, 1_400);
  await act(async () => fireEvent.click(menu));
  expect(router.state.location.pathname).toBe("/products");
  expect(window.scrollY).toBe(0);

  await act(async () => {
    await router.navigate(-1);
  });
  await vi.waitFor(() => expect(window.scrollY).toBe(1_400));

  await act(() => router.navigate(`/stats/products/${PRODUCT}`));
  const next = await screen.findByRole("link", { name: "다음" });
  scrollTo(0, 900);
  await act(async () => fireEvent.click(next));
  expect(router.state.location.search).toBe("?period=LAST_30_DAYS&page=1");
  expect(window.scrollY).toBe(900);
});
