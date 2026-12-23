import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { act, fireEvent, render, screen, waitFor } from "@testing-library/react";
import { closeError, ErrorAlertHost } from "@commerce/ui/error-alert";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";

import { CheckoutPanel } from "./checkout-panel";

const toss = vi.hoisted(() => {
  const widgets = {
    setAmount: vi.fn(async () => {}),
    renderPaymentMethods: vi.fn(async () => ({ destroy: vi.fn(async () => {}) })),
    renderAgreement: vi.fn(async () => ({ destroy: vi.fn(async () => {}) })),
    requestPayment: vi.fn(async () => {}),
  };
  const payment = { requestPayment: vi.fn(async () => {}), destroy: vi.fn(async () => {}) };
  const sdk = { widgets: vi.fn(() => widgets), payment: vi.fn(() => payment) };
  return {
    widgets,
    payment,
    sdk,
    loadTossPayments: vi.fn(async () => sdk),
  };
});

vi.mock("@tosspayments/tosspayments-sdk", () => ({
  ANONYMOUS: "@@ANONYMOUS",
  loadTossPayments: toss.loadTossPayments,
}));

const ORDER_ID = "01a20000-0000-7000-8000-000000000001";
const fetchMock = vi.fn();

function json(body: unknown) {
  return new Response(JSON.stringify(body), {
    status: 200,
    headers: { "Content-Type": "application/json" },
  });
}

function renderPanel() {
  const client = new QueryClient({ defaultOptions: { queries: { retry: false } } });
  return render(
    <QueryClientProvider client={client}>
      <CheckoutPanel
        orderId={ORDER_ID}
        orderName="키보드 외 1건"
        amount={24_700}
        onSettled={() => {}}
      />
      <ErrorAlertHost />
    </QueryClientProvider>,
  );
}

beforeEach(() => {
  fetchMock.mockReset();
  vi.stubGlobal("fetch", fetchMock);
  vi.clearAllMocks();
});

afterEach(() => {
  act(closeError);
  vi.unstubAllGlobals();
});

describe("결제 칸 고르기 (ADR 0043)", () => {
  it("서버가 가짜 PG 면 테스트 결제 버튼", async () => {
    fetchMock.mockResolvedValue(json({ gateway: "fake", clientKey: null }));
    renderPanel();

    expect(await screen.findByRole("button", { name: "테스트 결제" })).toBeInTheDocument();
    expect(fetchMock.mock.calls[0][0]).toBe("/api/payments/checkout");
    expect(toss.loadTossPayments).not.toHaveBeenCalled();
  });

  it("서버가 토스면 결제위젯을 금액과 함께 그리고, 결제하기로 결제창을 연다(비회원, 돌아올 주소는 이 주문)", async () => {
    fetchMock.mockResolvedValue(json({ gateway: "toss", clientKey: "test_gck_dummy" }));
    renderPanel();

    const button = await screen.findByRole("button", { name: "결제하기" });
    expect(toss.loadTossPayments).toHaveBeenCalledWith("test_gck_dummy");
    expect(toss.widgets.setAmount).toHaveBeenCalledWith({ currency: "KRW", value: 24_700 });
    expect(toss.widgets.renderPaymentMethods).toHaveBeenCalled();
    expect(toss.widgets.renderAgreement).toHaveBeenCalled();

    fireEvent.click(button);
    await waitFor(() => expect(toss.widgets.requestPayment).toHaveBeenCalledTimes(1));
    expect(toss.widgets.requestPayment).toHaveBeenCalledWith({
      orderId: ORDER_ID,
      orderName: "키보드 외 1건",
      successUrl: `${window.location.origin}/orders/${ORDER_ID}/payment/success`,
      failUrl: `${window.location.origin}/orders/${ORDER_ID}/payment/fail`,
    });
  });

  it("초기화 도중 정리되면(StrictMode 등) 그리지 않고, 정리 뒤에 그려진 위젯은 없앤다", async () => {
    // 화면을 두 번 그리므로 응답도 매번 새로
    fetchMock.mockImplementation(async () =>
      json({ gateway: "toss", clientKey: "test_gck_dummy" }),
    );
    let release: () => void = () => {};
    toss.loadTossPayments.mockImplementationOnce(
      () =>
        new Promise((resolve) => {
          release = () => resolve(toss.sdk);
        }),
    );
    const { unmount } = renderPanel();
    await waitFor(() => expect(toss.loadTossPayments).toHaveBeenCalledTimes(1));

    unmount();
    release();
    await new Promise((r) => setTimeout(r, 0));
    expect(toss.widgets.renderPaymentMethods).not.toHaveBeenCalled();

    // 그리는 중에 정리되면 그려진 위젯을 없앤다
    const destroy = vi.fn(async () => {});
    let finishRender: () => void = () => {};
    toss.widgets.renderPaymentMethods.mockImplementationOnce(
      () => new Promise((resolve) => (finishRender = () => resolve({ destroy }))),
    );
    const second = renderPanel();
    await waitFor(() => expect(toss.widgets.renderPaymentMethods).toHaveBeenCalledTimes(1));
    second.unmount();
    finishRender();
    await waitFor(() => expect(destroy).toHaveBeenCalledTimes(1));
  });

  it("결제수단·약관 중 하나만 그려지고 다른 하나가 실패해도, 떠날 때 그려진 위젯을 없앤다", async () => {
    fetchMock.mockImplementation(async () =>
      json({ gateway: "toss", clientKey: "test_gck_dummy" }),
    );
    const destroy = vi.fn(async () => {});
    toss.widgets.renderPaymentMethods.mockResolvedValueOnce({ destroy });
    toss.widgets.renderAgreement.mockRejectedValueOnce(new Error("agreement"));
    const { unmount } = renderPanel();

    expect(await screen.findByRole("alert")).toHaveTextContent("결제창을 불러오지 못했습니다");
    expect(destroy).not.toHaveBeenCalled();
    unmount();
    expect(destroy).toHaveBeenCalledTimes(1);
  });

  it("결제위젯을 불러오지 못하면 안내", async () => {
    fetchMock.mockResolvedValue(json({ gateway: "toss", clientKey: "test_gck_dummy" }));
    toss.loadTossPayments.mockRejectedValueOnce(new Error("network"));
    renderPanel();

    expect(await screen.findByRole("alert")).toHaveTextContent("결제창을 불러오지 못했습니다");
  });

  it("API 개별 연동 키면 결제위젯을 그리지 않고, 버튼으로 카드·간편결제 결제창을 연다", async () => {
    fetchMock.mockResolvedValue(json({ gateway: "toss", clientKey: "test_ck_dummy" }));
    renderPanel();

    const button = await screen.findByRole("button", { name: "카드·간편결제로 결제하기" });
    expect(toss.loadTossPayments).not.toHaveBeenCalled();

    fireEvent.click(button);
    await waitFor(() => expect(toss.payment.requestPayment).toHaveBeenCalledTimes(1));
    expect(toss.loadTossPayments).toHaveBeenCalledWith("test_ck_dummy");
    expect(toss.sdk.payment).toHaveBeenCalledWith({ customerKey: "@@ANONYMOUS" });
    expect(toss.sdk.widgets).not.toHaveBeenCalled();
    expect(toss.payment.requestPayment).toHaveBeenCalledWith({
      method: "CARD",
      amount: { currency: "KRW", value: 24_700 },
      orderId: ORDER_ID,
      orderName: "키보드 외 1건",
      successUrl: `${window.location.origin}/orders/${ORDER_ID}/payment/success`,
      failUrl: `${window.location.origin}/orders/${ORDER_ID}/payment/fail`,
    });
  });

  it("결제창을 스스로 닫으면 알리지 않고 다시 누를 수 있다", async () => {
    fetchMock.mockResolvedValue(json({ gateway: "toss", clientKey: "test_ck_dummy" }));
    toss.payment.requestPayment.mockRejectedValueOnce(
      Object.assign(new Error("closed"), { code: "USER_CANCEL" }),
    );
    renderPanel();

    fireEvent.click(await screen.findByRole("button", { name: "카드·간편결제로 결제하기" }));
    await waitFor(() => expect(toss.payment.requestPayment).toHaveBeenCalledTimes(1));
    expect(await screen.findByRole("button", { name: "카드·간편결제로 결제하기" })).toBeEnabled();
    expect(screen.queryByRole("alertdialog")).not.toBeInTheDocument();
  });

  it("결제창을 연 채 화면을 떠나면 결제창을 닫는다", async () => {
    fetchMock.mockResolvedValue(json({ gateway: "toss", clientKey: "test_ck_dummy" }));
    // 결제창이 열려 있는 동안 requestPayment 는 끝나지 않는다
    toss.payment.requestPayment.mockImplementationOnce(() => new Promise(() => {}));
    const { unmount } = renderPanel();

    fireEvent.click(await screen.findByRole("button", { name: "카드·간편결제로 결제하기" }));
    await waitFor(() => expect(toss.payment.requestPayment).toHaveBeenCalledTimes(1));
    unmount();
    expect(toss.payment.destroy).toHaveBeenCalledTimes(1);
  });

  it("SDK 를 불러오는 사이에 화면을 떠나면 결제창을 열지 않는다", async () => {
    fetchMock.mockResolvedValue(json({ gateway: "toss", clientKey: "test_ck_dummy" }));
    let release: () => void = () => {};
    toss.loadTossPayments.mockImplementationOnce(
      () => new Promise((resolve) => (release = () => resolve(toss.sdk))),
    );
    const { unmount } = renderPanel();

    fireEvent.click(await screen.findByRole("button", { name: "카드·간편결제로 결제하기" }));
    await waitFor(() => expect(toss.loadTossPayments).toHaveBeenCalledTimes(1));
    unmount();
    release();
    await new Promise((r) => setTimeout(r, 0));
    expect(toss.payment.requestPayment).not.toHaveBeenCalled();
  });

  it("결제창을 열지 못하면 안내", async () => {
    fetchMock.mockResolvedValue(json({ gateway: "toss", clientKey: "test_ck_dummy" }));
    toss.payment.requestPayment.mockRejectedValueOnce(
      Object.assign(new Error("bad"), { code: "UNKNOWN" }),
    );
    renderPanel();

    fireEvent.click(await screen.findByRole("button", { name: "카드·간편결제로 결제하기" }));
    expect(await screen.findByRole("alertdialog")).toHaveTextContent("결제창을 열지 못했습니다");
  });

  it("설정을 읽지 못하면 안내", async () => {
    fetchMock.mockResolvedValue(new Response("{}", { status: 500 }));
    renderPanel();

    expect(await screen.findByRole("alert")).toHaveTextContent("결제 정보를 불러오지 못했습니다");
  });
});
