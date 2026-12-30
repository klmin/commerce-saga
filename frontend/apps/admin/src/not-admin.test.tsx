import { render, screen } from "@testing-library/react";
import { QueryClientProvider } from "@tanstack/react-query";
import { RouterProvider } from "react-router";
import { afterEach, beforeEach, expect, it, vi } from "vitest";

const SHOP = "http://localhost:5173/oauth2/authorization/auto";
const USER = {
  userId: "01900000-0000-7000-8001-000000000001",
  nickname: "푸른고래",
  roles: ["USER"],
};

/** 앱의 queryClient 는 모듈에 하나라 테스트마다 새로 읽는다 */
async function renderAs(me: object) {
  vi.stubGlobal("fetch", (input: string) =>
    Promise.resolve(
      input.startsWith("/api/me") ? Response.json(me) : new Response("", { status: 500 }),
    ),
  );
  const { queryClient, router } = await import("./app");
  render(
    <QueryClientProvider client={queryClient}>
      <RouterProvider router={router} />
    </QueryClientProvider>,
  );
}

beforeEach(() => {
  vi.resetModules();
  vi.stubGlobal("scrollTo", vi.fn());
});

afterEach(() => vi.unstubAllGlobals());

it("관리자가 아니면 메뉴 없이 안내와 갈 곳만 보인다", async () => {
  await renderAs({ ...USER, shopUrl: SHOP });
  expect(
    await screen.findByRole("heading", { name: "관리자만 볼 수 있는 화면입니다" }),
  ).toBeInTheDocument();
  expect(screen.getByText(/지금 푸른고래님으로 로그인했습니다/)).toBeInTheDocument();
  expect(screen.queryByRole("navigation")).not.toBeInTheDocument();
  expect(screen.getByRole("link", { name: "쇼핑몰로 가기" })).toHaveAttribute("href", SHOP);

  const logout = screen.getByRole("button", { name: "다른 계정으로 로그인" }).closest("form")!;
  expect(logout).toHaveAttribute("action", "/logout");
});

it("쇼핑몰 주소를 모르는 옛 Gateway 면 다른 계정으로 로그인만 보인다", async () => {
  await renderAs(USER);
  expect(await screen.findByRole("button", { name: "다른 계정으로 로그인" })).toBeInTheDocument();
  expect(screen.queryByRole("link", { name: "쇼핑몰로 가기" })).not.toBeInTheDocument();
});

it("관리자면 메뉴가 보인다", async () => {
  await renderAs({ ...USER, roles: ["ADMIN", "USER"], shopUrl: SHOP });
  expect(await screen.findByRole("link", { name: "상품 관리" })).toBeInTheDocument();
  expect(screen.getByRole("button", { name: "로그아웃" })).toBeInTheDocument();
});
