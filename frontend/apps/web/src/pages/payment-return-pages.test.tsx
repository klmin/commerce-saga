import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { render, screen, waitFor } from "@testing-library/react";
import { createMemoryRouter, RouterProvider } from "react-router";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";

import { PaymentFailPage, PaymentSuccessPage } from "./payment-return-pages";

const ORDER_ID = "01a20000-0000-7000-8000-000000000001";
const fetchMock = vi.fn();

function renderAt(url: string) {
  const router = createMemoryRouter(
    [
      { path: "/orders/:orderId", element: <p>주문 화면</p> },
      { path: "/orders/:orderId/payment/success", element: <PaymentSuccessPage /> },
      { path: "/orders/:orderId/payment/fail", element: <PaymentFailPage /> },
    ],
    { initialEntries: [url] },
  );
  render(
    <QueryClientProvider client={new QueryClient()}>
      <RouterProvider router={router} />
    </QueryClientProvider>,
  );
  return router;
}

beforeEach(() => {
  fetchMock.mockReset();
  vi.stubGlobal("fetch", fetchMock);
});

afterEach(() => {
  vi.unstubAllGlobals();
});

describe("토스 결제창에서 돌아옴 (ADR 0043)", () => {
  it("성공: 결제 키·금액을 한 번 보내고 주문 화면으로", async () => {
    fetchMock.mockResolvedValue(new Response(null, { status: 202 }));
    const router = renderAt(
      `/orders/${ORDER_ID}/payment/success?paymentType=NORMAL&orderId=${ORDER_ID}&paymentKey=tgen_pk&amount=24700`,
    );

    expect(await screen.findByText("주문 화면")).toBeInTheDocument();
    expect(router.state.location.pathname).toBe(`/orders/${ORDER_ID}`);
    expect(fetchMock).toHaveBeenCalledTimes(1);
    const [path, init] = fetchMock.mock.calls[0];
    expect(path).toBe(`/api/orders/${ORDER_ID}/payment`);
    expect(JSON.parse(init.body as string)).toEqual({ paymentKey: "tgen_pk", amount: 24_700 });
  });

  it("성공이지만 서버가 거절(409)하면 안내하고 주문으로 갈 수 있다", async () => {
    fetchMock.mockResolvedValue(
      new Response(
        JSON.stringify({ status: 409, title: "Conflict", code: "NOT_AWAITING_PAYMENT" }),
        {
          status: 409,
          headers: { "Content-Type": "application/problem+json" },
        },
      ),
    );
    renderAt(`/orders/${ORDER_ID}/payment/success?orderId=${ORDER_ID}&paymentKey=pk&amount=100`);

    expect(await screen.findByRole("alert")).toHaveTextContent("결제할 수 없습니다");
    expect(screen.getByRole("link", { name: "주문 보기" })).toHaveAttribute(
      "href",
      `/orders/${ORDER_ID}`,
    );
  });

  it("다른 주문의 결과면 보내지 않는다", async () => {
    renderAt(`/orders/${ORDER_ID}/payment/success?orderId=other-order&paymentKey=pk&amount=100`);

    expect(await screen.findByRole("alert")).toHaveTextContent("이 주문과 맞지 않습니다");
    await waitFor(() => expect(fetchMock).not.toHaveBeenCalled());
  });

  it("실패: 토스 문구를 보이고 주문으로 돌아가 다시 결제할 수 있다", async () => {
    renderAt(
      `/orders/${ORDER_ID}/payment/fail?code=REJECT_CARD_COMPANY&message=${encodeURIComponent("카드 거절")}&orderId=${ORDER_ID}`,
    );

    expect(await screen.findByRole("alert")).toHaveTextContent("결제하지 못했습니다: 카드 거절");
    expect(screen.getByRole("link", { name: "주문으로 돌아가 다시 결제" })).toHaveAttribute(
      "href",
      `/orders/${ORDER_ID}`,
    );
    expect(fetchMock).not.toHaveBeenCalled();
  });
});
