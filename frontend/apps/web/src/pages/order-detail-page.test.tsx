import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { act, fireEvent, render, screen } from "@testing-library/react";
import { createMemoryRouter, RouterProvider } from "react-router";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";

import { OrderDetailPage } from "./order-detail-page";

const ID = "01a20000-0000-7000-8000-000000000001";
const PRODUCT = "01900000-0000-7000-8000-000000000001";

let order: Record<string, unknown>;
let sagaState: string;

const json = (body: unknown) =>
  new Response(JSON.stringify(body), {
    status: 200,
    headers: { "Content-Type": "application/json" },
  });

function serve(input: RequestInfo | URL) {
  const url = String(input);
  if (url.endsWith("/saga")) {
    return Promise.resolve(
      json({
        orderId: ID,
        state: sagaState,
        finished: false,
        compensating: false,
        pointUsed: false,
        failureReason: null,
        history: [],
      }),
    );
  }
  if (url.endsWith("/cancel")) {
    order = { ...order, cancelRequestedAt: "2026-12-23T00:01:00Z" };
    return Promise.resolve(json(order));
  }
  return Promise.resolve(url.includes("/api/orders/") ? json(order) : json([]));
}

function renderPage(state?: unknown) {
  const router = createMemoryRouter([{ path: "/orders/:orderId", element: <OrderDetailPage /> }], {
    initialEntries: [{ pathname: `/orders/${ID}`, state }],
  });
  render(
    <QueryClientProvider
      client={new QueryClient({ defaultOptions: { queries: { retry: false } } })}
    >
      <RouterProvider router={router} />
    </QueryClientProvider>,
  );
  return router;
}

const tick = (ms: number) => act(() => vi.advanceTimersByTimeAsync(ms));

beforeEach(() => {
  vi.useFakeTimers();
  vi.stubGlobal("fetch", vi.fn(serve));
  sagaState = "PAYING";
  order = {
    orderId: ID,
    status: "PENDING",
    totalAmount: 39_000,
    pointAmount: 0,
    paidAmount: 39_000,
    cancelReason: null,
    lines: [{ productId: PRODUCT, quantity: 1, unitPrice: 39_000 }],
    createdAt: "2026-12-23T00:00:00Z",
    updatedAt: "2026-12-23T00:00:00Z",
  };
});

afterEach(() => {
  vi.useRealTimers();
  vi.unstubAllGlobals();
});

describe("결제·취소 결과가 날 때까지 안내", () => {
  it("결제: 승인이 끝나야 주문 화면이 보인다", async () => {
    const router = renderPage({ processing: "payment" });
    await tick(2_000);
    // 넘겨받은 상태는 지워 새로고침하면 다시 보이지 않는다
    expect(router.state.location.state).toBeNull();
    expect(screen.getByText("결제를 확인하고 있습니다")).toBeInTheDocument();
    expect(screen.queryByTestId("saga-state")).not.toBeInTheDocument();

    sagaState = "COMPLETED";
    order = { ...order, status: "COMPLETED" };
    await tick(2_000);
    expect(screen.getByTestId("saga-state")).toHaveTextContent("완료");
    expect(screen.queryByText("결제를 확인하고 있습니다")).not.toBeInTheDocument();
  });

  it("결제: 오래 걸리면 진행 상황을 보인다", async () => {
    renderPage({ processing: "payment" });
    await tick(31_000);
    expect(screen.getByTestId("saga-state")).toHaveTextContent("결제 중");
  });

  it("취소: 되돌리기가 끝나야 결과가 보인다", async () => {
    sagaState = "AWAITING_PAYMENT";
    renderPage();
    await tick(1_000);
    fireEvent.click(screen.getByRole("button", { name: "주문 취소" }));
    fireEvent.click(screen.getByRole("button", { name: "취소하기" }));
    sagaState = "RELEASING_STOCK";
    await tick(2_000);
    expect(screen.getByText("취소를 처리하고 있습니다")).toBeInTheDocument();

    sagaState = "CANCELLED";
    order = { ...order, status: "CANCELLED", cancelReason: "사용자 취소" };
    await tick(2_000);
    expect(screen.getByTestId("saga-state")).toHaveTextContent("취소");
    expect(screen.queryByText("취소를 처리하고 있습니다")).not.toBeInTheDocument();
  });

  it("진행 상황 보기를 누르면 기다리지 않고 주문 화면을 본다", async () => {
    renderPage({ processing: "payment" });
    await tick(1_000);
    fireEvent.click(screen.getByRole("button", { name: "진행 상황 보기" }));
    expect(screen.getByTestId("saga-state")).toHaveTextContent("결제 중");
  });
});
