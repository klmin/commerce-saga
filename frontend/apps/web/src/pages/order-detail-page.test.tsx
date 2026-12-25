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
        paymentDueAt: sagaState === "AWAITING_PAYMENT" ? "2026-12-23T00:10:45Z" : null,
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

it("완료된 주문은 취소하지 않은 상품에만 리뷰 쓰기가 있다 (ADR 0051)", async () => {
  sagaState = "COMPLETED";
  const other = "01900000-0000-7000-8000-000000000002";
  order = {
    ...order,
    status: "COMPLETED",
    lines: [
      { productId: PRODUCT, quantity: 1, unitPrice: 39_000, cancelled: false },
      { productId: other, quantity: 1, unitPrice: 1_000, cancelled: true },
    ],
  };
  renderPage();
  await tick(1_000);
  expect(
    screen.getAllByRole("link", { name: /리뷰 쓰기$/ }).map((a) => a.getAttribute("href")),
  ).toEqual([`/products/${PRODUCT}#reviews`]);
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
    fireEvent.click(screen.getByRole("button", { name: "결제하지 않고 취소" }));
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

  it("결제 전: 결제 기한을 보이고, 결제가 끝나면 문구가 주문 취소로 바뀐다 (ADR 0043)", async () => {
    sagaState = "AWAITING_PAYMENT";
    renderPage();
    await tick(1_000);
    expect(screen.getByText(/09:10까지 결제해 주세요/)).toBeInTheDocument();
    expect(screen.queryByRole("button", { name: "주문 취소" })).not.toBeInTheDocument();

    sagaState = "COMPLETED";
    order = { ...order, status: "COMPLETED" };
    await tick(2_000);
    expect(screen.getByRole("button", { name: "주문 취소" })).toBeInTheDocument();
    expect(screen.queryByText(/까지 결제해 주세요/)).not.toBeInTheDocument();
  });

  it("취소: 환불이 끝나야 결과가 보인다 (ADR 0045)", async () => {
    sagaState = "CANCELLED";
    const refund = { cancellationId: null, amount: 39_000, updatedAt: "2026-12-23T00:02:00Z" };
    order = { ...order, status: "CANCELLED", refunds: [{ ...refund, status: "PENDING" }] };
    renderPage({ processing: "cancel" });
    await tick(2_000);
    expect(screen.getByText("취소를 처리하고 있습니다")).toBeInTheDocument();

    order = { ...order, refunds: [{ ...refund, status: "REFUNDED" }] };
    await tick(2_000);
    expect(screen.getByRole("region", { name: "환불" })).toHaveTextContent(
      "환불 39,000원환불 완료",
    );
  });

  it("취소가 먼저 끝나고 환불 소식이 늦게 와도 기다렸다 보인다", async () => {
    sagaState = "CANCELLED";
    const now = new Date().toISOString();
    const cancellation = {
      cancellationId: "01a20000-0000-7000-8000-0000000000c1",
      productIds: [PRODUCT],
      refundAmount: 39_000,
      refundPoint: 0,
      reason: null,
      status: "COMPLETED",
      createdAt: now,
      completedAt: now,
      refundStatus: null as string | null,
    };
    order = { ...order, status: "CANCELLED", cancellations: [cancellation], refunds: [] };
    renderPage({ processing: "cancel" });
    await tick(4_000);
    expect(screen.getByText("취소를 처리하고 있습니다")).toBeInTheDocument();

    order = { ...order, cancellations: [{ ...cancellation, refundStatus: "REFUNDED" }] };
    await tick(4_000);
    expect(screen.getByRole("region", { name: "취소·반품 내역" })).toHaveTextContent("환불 완료");
  });

  it("환불 지연은 기다리지 않고 안내한다", async () => {
    sagaState = "COMPLETED";
    order = {
      ...order,
      status: "COMPLETED",
      cancellations: [
        {
          cancellationId: "c1",
          productIds: [PRODUCT],
          refundAmount: 10_000,
          refundPoint: 0,
          reason: null,
          status: "COMPLETED",
          createdAt: "2026-12-23T00:01:00Z",
          completedAt: "2026-12-23T00:01:05Z",
          refundStatus: "FAILED",
        },
      ],
      refunds: [
        {
          cancellationId: "c1",
          amount: 10_000,
          status: "FAILED",
          updatedAt: "2026-12-23T00:02:00Z",
        },
      ],
    };
    renderPage({ processing: "cancel" });
    await tick(2_000);
    const history = screen.getByRole("region", { name: "취소·반품 내역" });
    expect(history).toHaveTextContent("환불 지연");
    expect(history).toHaveTextContent("확인 후 처리해 드릴게요");
    // 상품별 환불은 취소 건에만 보인다
    expect(screen.queryByRole("region", { name: "환불" })).not.toBeInTheDocument();
  });

  it("진행 상황 보기를 누르면 기다리지 않고 주문 화면을 본다", async () => {
    renderPage({ processing: "payment" });
    await tick(1_000);
    fireEvent.click(screen.getByRole("button", { name: "진행 상황 보기" }));
    expect(screen.getByTestId("saga-state")).toHaveTextContent("결제 중");
  });
});
