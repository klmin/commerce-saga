import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { render, screen } from "@testing-library/react";
import { MemoryRouter } from "react-router";
import { afterEach, expect, it, vi } from "vitest";

import { HomeNotice } from "@/components/home-notice";

import { NoticesPage } from "./notices-page";

const notice = (n: number, title: string) => ({
  id: `01900000-0000-7000-8005-${String(n).padStart(12, "0")}`,
  placement: "NOTICE",
  title,
  description: `${title} 내용`,
  startsAt: "2026-12-26T15:00:00Z",
});

afterEach(() => vi.unstubAllGlobals());

function open(posts: unknown[], path = "/notices") {
  vi.stubGlobal(
    "fetch",
    vi.fn(() => Promise.resolve(Response.json(posts))),
  );
  render(
    <QueryClientProvider
      client={new QueryClient({ defaultOptions: { queries: { retry: false } } })}
    >
      <MemoryRouter initialEntries={[path]}>
        <HomeNotice />
        <NoticesPage />
      </MemoryRouter>
    </QueryClientProvider>,
  );
}

it("홈에는 가장 앞의 공지만 보이고, 누르고 온 공지는 펼쳐져 있다", async () => {
  const [first, second] = [notice(2, "배송 안내"), notice(1, "점검 안내")];
  open([first, second], `/notices#${first.id}`);

  expect(await screen.findByRole("link", { name: "공지 배송 안내" })).toHaveAttribute(
    "href",
    `/notices#${first.id}`,
  );
  expect(screen.queryByRole("link", { name: /점검 안내/ })).not.toBeInTheDocument();
  expect(screen.getByText("배송 안내 내용")).toBeVisible();
  expect(screen.getByText("점검 안내 내용")).not.toBeVisible();
  // 올린 날은 한국 날짜
  expect(screen.getAllByText("2026년 12월 27일")).toHaveLength(2);
});

it("공지가 없으면 없다고 알리고 홈에는 자리도 없다", async () => {
  open([]);
  expect(await screen.findByText("올라온 공지가 없습니다.")).toBeInTheDocument();
  expect(screen.queryByRole("link")).not.toBeInTheDocument();
});
