import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { render, screen } from "@testing-library/react";
import { afterEach, expect, it, vi } from "vitest";

import { Visitors } from "./visitors";

function open(response: Response) {
  vi.stubGlobal(
    "fetch",
    vi.fn(() => Promise.resolve(response)),
  );
  render(
    <QueryClientProvider
      client={new QueryClient({ defaultOptions: { queries: { retry: false } } })}
    >
      <Visitors />
    </QueryClientProvider>,
  );
}

const days = (...counts: number[]) =>
  new Response(
    JSON.stringify({
      days: counts.map((visitors, i) => ({ date: `2026-12-${24 + i}`, visitors })),
    }),
  );

afterEach(() => vi.unstubAllGlobals());

it("마지막 날을 오늘로, 그 앞을 어제로 보이고 날짜마다 수를 읽을 수 있다", async () => {
  open(days(3, 0, 1234));
  expect(await screen.findByTestId("visitors-today")).toHaveTextContent("1,234명");
  expect(screen.getByText("어제 0명")).toBeInTheDocument();
  expect(screen.getAllByRole("listitem").map((day) => day.textContent)).toEqual([
    "12월 24일 3명",
    "12월 25일 0명",
    "12월 26일 1,234명",
  ]);
});

it("아무도 오지 않았어도 0명으로 보인다", async () => {
  open(days(0, 0));
  expect(await screen.findByTestId("visitors-today")).toHaveTextContent("0명");
  expect(screen.getByText("가장 많은 날 0명")).toBeInTheDocument();
});

it("못 읽으면 다시 시도할 수 있다", async () => {
  open(new Response("", { status: 500 }));
  expect(await screen.findByRole("button", { name: "다시 시도" })).toBeInTheDocument();
});
