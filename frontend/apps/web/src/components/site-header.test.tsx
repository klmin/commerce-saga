import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { fireEvent, render, screen, waitFor } from "@testing-library/react";
import { createMemoryRouter, RouterProvider } from "react-router";
import { describe, expect, it, vi } from "vitest";

import { SiteHeader } from "@/components/site-header";

vi.mock("@commerce/bff/session", () => ({
  LogoutForm: () => null,
  useMe: () => ({ data: null, isError: false }),
}));
vi.mock("@/hooks/use-categories", () => ({
  useCategories: () => ({
    data: [
      { code: "digital", name: "디지털" },
      { code: "kitchen", name: "주방" },
    ],
  }),
}));

function open(url: string) {
  const router = createMemoryRouter([{ path: "*", element: <SiteHeader /> }], {
    initialEntries: [url],
  });
  render(
    <QueryClientProvider client={new QueryClient()}>
      <RouterProvider router={router} />
    </QueryClientProvider>,
  );
  return router;
}

const input = () => screen.getByLabelText("상품 검색어");
const type = (value: string) => fireEvent.change(input(), { target: { value } });

describe("헤더 검색창", () => {
  it("쓰고 검색하지 않은 글자는 카테고리를 누르면 적용된 검색어로 돌아간다", async () => {
    const router = open("/?q=마우스");
    type("키보드");
    fireEvent.click(screen.getByRole("link", { name: "디지털" }));
    await waitFor(() => expect(router.state.location.search).toContain("category=digital"));
    expect(input()).toHaveValue("마우스");
  });

  it("상품 화면에서 쓰던 글자도 전체를 누르면 비운다", async () => {
    const router = open("/products/1");
    type("키보드");
    fireEvent.click(screen.getByRole("link", { name: "전체" }));
    await waitFor(() => expect(router.state.location.pathname).toBe("/"));
    expect(input()).toHaveValue("");
  });

  it("정렬만 바뀌면 쓰던 글자와 포커스를 지킨다", async () => {
    const router = open("/?q=마우스&category=digital");
    input().focus();
    type("키보드");
    await router.navigate("/?q=마우스&category=digital&sort=newest");
    await waitFor(() => expect(router.state.location.search).toContain("sort=newest"));
    expect(input()).toHaveValue("키보드");
    expect(input()).toHaveFocus();
  });
});
