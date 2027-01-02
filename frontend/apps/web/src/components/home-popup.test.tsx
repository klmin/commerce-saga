import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { cleanup, fireEvent, render, screen, waitFor } from "@testing-library/react";
import { MemoryRouter } from "react-router";
import { afterEach, beforeEach, expect, it, vi } from "vitest";

import { HomePopup } from "./home-popup";

const popup = (n: number, title: string, linkPath: string | null) => ({
  id: `01900000-0000-7000-8005-${String(n).padStart(12, "0")}`,
  placement: "POPUP",
  title,
  description: "설명",
  linkPath,
});

beforeEach(() => {
  localStorage.clear();
  sessionStorage.clear();
  vi.stubGlobal(
    "fetch",
    vi.fn(() =>
      Promise.resolve(
        Response.json([
          // 이 화면이 모르는 자리는 건너뛴다
          { id: "x", placement: "SOMETHING_NEW" },
          popup(1, "점검 안내", null),
          popup(2, "겨울 이벤트", "/events"),
        ]),
      ),
    ),
  );
});

afterEach(() => {
  vi.useRealTimers();
  vi.unstubAllGlobals();
});

function open() {
  cleanup();
  render(
    <QueryClientProvider
      client={new QueryClient({ defaultOptions: { queries: { retry: false } } })}
    >
      <MemoryRouter>
        <HomePopup />
      </MemoryRouter>
    </QueryClientProvider>,
  );
}

const click = (role: "button" | "link", name: string) =>
  fireEvent.click(screen.getByRole(role, { name }));

it("하나를 닫으면 다음 것이 뜨고, 주소가 있을 때만 자세히 보기가 있다", async () => {
  open();
  expect(await screen.findByRole("dialog", { name: "점검 안내" })).toHaveFocus();
  expect(screen.queryByRole("link")).not.toBeInTheDocument();

  click("button", "닫기");
  await screen.findByRole("dialog", { name: "겨울 이벤트" });
  expect(screen.getByRole("link", { name: "자세히 보기" })).toHaveAttribute("href", "/events");

  click("link", "자세히 보기");
  await waitFor(() => expect(screen.queryByRole("dialog")).not.toBeInTheDocument());

  // 다른 화면에 갔다 와도 이 탭에서는 다시 뜨지 않는다
  open();
  await waitFor(() => expect(fetch).toHaveBeenCalledTimes(2));
  await new Promise((resolve) => setTimeout(resolve, 20));
  expect(screen.queryByRole("dialog")).not.toBeInTheDocument();
});

it("다른 사이트로 가는 자세히 보기는 도메인을 보이고 새 창으로 연다", async () => {
  vi.mocked(fetch).mockResolvedValue(
    Response.json([popup(1, "차트라인", "https://chart.klmin.dev/")]),
  );
  open();
  const link = await screen.findByRole("link", { name: /^자세히 보기\s*chart\.klmin\.dev/ });
  expect(link).toHaveAttribute("href", "https://chart.klmin.dev/");
  expect(link).toHaveAttribute("target", "_blank");
});

it("닫기는 새로 열면 다시 뜨고, 오늘 하루 보지 않기는 한국의 자정이 지나야 다시 뜬다", async () => {
  vi.useFakeTimers({ toFake: ["Date"], now: new Date("2026-12-27T14:59:00Z") });
  open();
  await screen.findByRole("dialog", { name: "점검 안내" });
  click("button", "오늘 하루 보지 않기");
  await screen.findByRole("dialog", { name: "겨울 이벤트" });
  click("button", "닫기");

  sessionStorage.clear();
  open();
  await screen.findByRole("dialog", { name: "겨울 이벤트" });

  vi.setSystemTime(new Date("2026-12-27T15:00:00Z"));
  open();
  await screen.findByRole("dialog", { name: "점검 안내" });
});
