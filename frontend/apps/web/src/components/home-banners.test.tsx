import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { render, screen, waitFor } from "@testing-library/react";
import { MemoryRouter } from "react-router";
import { afterEach, expect, it, vi } from "vitest";

import { HomeBanners } from "./home-banners";

afterEach(() => vi.unstubAllGlobals());

function open(response: Response) {
  const fetched = vi.fn(() => Promise.resolve(response));
  vi.stubGlobal("fetch", fetched);
  render(
    <QueryClientProvider
      client={new QueryClient({ defaultOptions: { queries: { retry: false } } })}
    >
      <MemoryRouter>
        <HomeBanners />
      </MemoryRouter>
    </QueryClientProvider>,
  );
  return fetched;
}

it("배너를 누르면 관리자가 적은 화면으로 간다", async () => {
  open(
    Response.json([
      {
        id: "01900000-0000-7000-8005-000000000004",
        placement: "HOME_BANNER",
        title: "가입 쿠폰",
        description: "",
        linkPath: "/events",
        tone: "GREEN",
      },
    ]),
  );
  expect(await screen.findByRole("link", { name: "가입 쿠폰" })).toHaveAttribute("href", "/events");
  expect(screen.getByRole("link")).not.toHaveAttribute("target");
});

it("다른 사이트로 가는 배너는 도메인을 보이고 새 창으로 연다", async () => {
  open(
    Response.json([
      {
        id: "01900000-0000-7000-8005-000000000005",
        placement: "HOME_BANNER",
        title: "차트라인",
        description: "",
        linkPath: "https://chart.klmin.dev/",
        tone: "DARK",
      },
    ]),
  );
  const link = await screen.findByRole("link", { name: /^차트라인\s*chart\.klmin\.dev\s*새 창$/ });
  expect(link).toHaveAttribute("href", "https://chart.klmin.dev/");
  expect(link).toHaveAttribute("target", "_blank");
});

it("못 읽으면 자리도 없다", async () => {
  const fetched = open(new Response("", { status: 401 }));
  await waitFor(() => expect(fetched).toHaveBeenCalled());
  expect(screen.queryByRole("list")).not.toBeInTheDocument();
});
