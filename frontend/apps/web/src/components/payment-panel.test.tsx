import { act, fireEvent, render, screen, waitFor } from "@testing-library/react";
import { closeError, ErrorAlertHost } from "@commerce/ui/error-alert";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";

import { PaymentPanel } from "./payment-panel";

const ORDER_ID = "01a20000-0000-7000-8000-000000000001";
const fetchMock = vi.fn();

function problem(status: number, code: string) {
  return new Response(JSON.stringify({ status, title: "Conflict", detail: "server text", code }), {
    status,
    headers: { "Content-Type": "application/problem+json" },
  });
}

beforeEach(() => {
  fetchMock.mockReset();
  vi.stubGlobal("fetch", fetchMock);
});

afterEach(() => {
  act(closeError);
  vi.unstubAllGlobals();
});

describe("결제 칸 (ADR 0043, 테스트 결제)", () => {
  it("금액과 테스트 결제 안내를 보이고, 누르면 임의의 결제 키와 주문 금액을 한 번 낸다", async () => {
    let resolve: (r: Response) => void = () => {};
    fetchMock.mockReturnValue(new Promise<Response>((r) => (resolve = r)));
    const onSettled = vi.fn();
    render(<PaymentPanel orderId={ORDER_ID} amount={24_700} onSettled={onSettled} />);

    expect(screen.getByRole("region", { name: "결제하기" })).toHaveTextContent("24,700원");
    expect(screen.getByText(/실제로 돈이 나가지 않습니다/)).toBeInTheDocument();

    fireEvent.click(screen.getByRole("button", { name: "테스트 결제" }));
    // 응답 전에는 다시 누를 수 없다
    const busy = await screen.findByRole("button", { name: "결제 중..." });
    expect(busy).toBeDisabled();
    fireEvent.click(busy);
    expect(fetchMock).toHaveBeenCalledTimes(1);

    const [path, init] = fetchMock.mock.calls[0];
    expect(path).toBe(`/api/orders/${ORDER_ID}/payment`);
    expect(init.method).toBe("POST");
    const body = JSON.parse(init.body as string);
    expect(body.amount).toBe(24_700);
    expect(body.paymentKey).toMatch(/^test-[0-9a-f-]{36}$/);

    resolve(new Response(null, { status: 202 }));
    await waitFor(() => expect(onSettled).toHaveBeenCalledTimes(1));
    expect(screen.getByRole("button", { name: "결제 요청함" })).toBeDisabled();
    expect(screen.queryByRole("alertdialog")).not.toBeInTheDocument();
  });

  it("결제 대기가 아니면(409) 서버 문구 대신 안내를 보이고 주문을 다시 읽는다", async () => {
    fetchMock.mockResolvedValue(problem(409, "NOT_AWAITING_PAYMENT"));
    const onSettled = vi.fn();
    render(
      <>
        <PaymentPanel orderId={ORDER_ID} amount={10_000} onSettled={onSettled} />
        <ErrorAlertHost />
      </>,
    );

    fireEvent.click(screen.getByRole("button", { name: "테스트 결제" }));
    expect(await screen.findByRole("alertdialog")).toHaveTextContent(
      "이미 결제했거나 주문이 취소되어 결제할 수 없습니다",
    );
    expect(screen.getByRole("alertdialog")).not.toHaveTextContent("server text");
    expect(onSettled).toHaveBeenCalledTimes(1);
    // 확인하면 닫히고 다시 시도할 수 있다
    fireEvent.click(screen.getByRole("button", { name: "확인" }));
    expect(screen.queryByRole("alertdialog")).not.toBeInTheDocument();
    expect(screen.getByRole("button", { name: "테스트 결제" })).toBeEnabled();
  });

  it("금액이 다르면(409 AMOUNT_MISMATCH) 그 안내를", async () => {
    fetchMock.mockResolvedValue(problem(409, "AMOUNT_MISMATCH"));
    render(
      <>
        <PaymentPanel orderId={ORDER_ID} amount={10_000} onSettled={() => {}} />
        <ErrorAlertHost />
      </>,
    );
    fireEvent.click(screen.getByRole("button", { name: "테스트 결제" }));
    expect(await screen.findByRole("alertdialog")).toHaveTextContent("결제 금액이 주문과 달라");
  });

  it("서버에 닿지 않으면 다시 읽지 않고 잠시 뒤 다시 시도하라고", async () => {
    fetchMock.mockRejectedValue(new TypeError("Failed to fetch"));
    const onSettled = vi.fn();
    render(
      <>
        <PaymentPanel orderId={ORDER_ID} amount={10_000} onSettled={onSettled} />
        <ErrorAlertHost />
      </>,
    );
    fireEvent.click(screen.getByRole("button", { name: "테스트 결제" }));
    expect(await screen.findByRole("alertdialog")).toHaveTextContent("서버에 연결할 수 없습니다");
    expect(onSettled).not.toHaveBeenCalled();
  });
});
