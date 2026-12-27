import { closeError, ErrorAlertHost } from "@commerce/ui/error-alert";
import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { act, fireEvent, render, screen, waitFor, within } from "@testing-library/react";
import { createMemoryRouter, RouterProvider } from "react-router";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";

import { CartPage } from "./cart-page";
import { NewOrderPage } from "./new-order-page";

const KEYBOARD = "01900000-0000-7000-8000-000000000001";
const MOUSE = "01900000-0000-7000-8000-000000000002";
const SOLD_OUT = "01900000-0000-7000-8000-000000000005";
const PRICES: Record<string, [string, number]> = {
  [KEYBOARD]: ["키보드", 39_000],
  [MOUSE]: ["마우스", 25_000],
  [SOLD_OUT]: ["모니터암", 45_000],
};

let cart: { productId: string; quantity: number }[];
let puts: { quantity: number; respond: () => void }[];
let holdPuts: boolean;
let failPut: boolean;
let orders: unknown[];
let claimed: boolean;
let failMine: boolean;

const COUPON = "01900000-0000-7000-8004-000000000002";
const MINE = "01900000-0000-7000-8005-000000000001";
const coupon = {
  name: "감사 쿠폰",
  discountAmount: 3_000,
  minOrderAmount: 50_000,
  expiresAt: "2099-01-01T00:00:00Z",
};
const mine = {
  ...coupon,
  id: MINE,
  couponId: COUPON,
  status: "ISSUED",
  usedOrderId: null,
  issuedAt: "2026-12-27T00:00:00Z",
  usedAt: null,
};

const json = (body: unknown, status = 200) =>
  new Response(JSON.stringify(body), {
    status,
    headers: { "Content-Type": "application/json" },
  });

const cartBody = () => ({
  pricesAvailable: true,
  items: cart.map((i) => ({
    ...i,
    name: PRICES[i.productId][0],
    addedPrice: PRICES[i.productId][1],
    currentPrice: PRICES[i.productId][1],
    onSale: true,
    priceChanged: false,
  })),
});

async function serve(input: RequestInfo | URL, init?: RequestInit) {
  const url = String(input);
  const id = url.split("/").pop() ?? "";
  if (url.includes("/api/cart/items/")) {
    if (init?.method === "DELETE") {
      cart = cart.filter((i) => i.productId !== id);
      return json(cartBody());
    }
    if (failPut) {
      return json({ detail: "x" }, 503);
    }
    const { quantity } = JSON.parse(String(init?.body));
    cart = cart.map((i) => (i.productId === id ? { ...i, quantity } : i));
    const body = cartBody();
    await new Promise<void>((resolve) => {
      puts.push({ quantity, respond: resolve });
      if (!holdPuts) resolve();
    });
    return json(body);
  }
  if (url.endsWith("/api/cart")) return json(cartBody());
  if (url.includes("/api/stocks/")) {
    return json({ productId: id, available: id === SOLD_OUT ? 0 : 50, reserved: 0 });
  }
  if (url.endsWith("/claim")) {
    claimed = true;
    return json(mine);
  }
  if (url.endsWith("/api/coupons/mine")) {
    return claimed && failMine ? json({ detail: "x" }, 503) : json(claimed ? [mine] : []);
  }
  if (url.endsWith("/api/coupons")) {
    return json([
      { ...coupon, id: COUPON, remainingQuantity: 5, issueEndsAt: coupon.expiresAt, claimed },
    ]);
  }
  if (url.endsWith("/api/orders") && init?.method === "POST") {
    orders.push(JSON.parse(String(init.body)));
    return json({ detail: "x" }, 500);
  }
  if (url.includes("/api/products/")) {
    const [name, price] = PRICES[id];
    return json({ id, name, price, description: "", onSale: true });
  }
  if (url.includes("/api/products?")) return json({ items: [] });
  return json([]);
}

async function open(path: string) {
  const router = createMemoryRouter(
    [
      { path: "/cart", element: <CartPage /> },
      { path: "/orders/new", element: <NewOrderPage /> },
    ],
    { initialEntries: [path] },
  );
  render(
    <QueryClientProvider
      client={new QueryClient({ defaultOptions: { queries: { retry: false } } })}
    >
      <RouterProvider router={router} />
      <ErrorAlertHost />
    </QueryClientProvider>,
  );
  return router;
}

const click = (name: string) => fireEvent.click(screen.getByRole("button", { name }));

beforeEach(() => {
  cart = [
    { productId: KEYBOARD, quantity: 1 },
    { productId: MOUSE, quantity: 2 },
  ];
  puts = [];
  orders = [];
  claimed = false;
  failMine = false;
  holdPuts = false;
  failPut = false;
  vi.stubGlobal("fetch", vi.fn(serve));
});

afterEach(() => {
  act(() => closeError());
  vi.unstubAllGlobals();
});

describe("장바구니", () => {
  it("고른 상품만 합계에 들어가고 주문서에도 그것만 나온다", async () => {
    const router = await open("/cart");
    await screen.findByRole("button", { name: "선택한 상품 2개 주문하기" });
    expect(screen.getByTestId("cart-total")).toHaveTextContent("89,000원");

    fireEvent.click(screen.getByLabelText("키보드 선택"));
    expect(screen.getByTestId("cart-total")).toHaveTextContent("50,000원");
    click("선택한 상품 1개 주문하기");

    const lines = await screen.findByRole("list", { name: "주문 상품" });
    expect(router.state.location.search).toBe(`?cart=${MOUSE}`);
    expect(within(lines).getAllByRole("listitem")).toHaveLength(1);
    expect(screen.getByLabelText("마우스 수량")).toHaveValue("2");
    click("주문하기");
    await waitFor(() => expect(orders).toHaveLength(1));
    expect(orders[0]).toMatchObject({
      fromCart: true,
      lines: [{ productId: MOUSE, quantity: 2, unitPrice: 25_000 }],
    });
  });

  it("빠르게 여러 번 눌러도 순서대로 저장하고, 앞 응답이 뒤에 누른 수량을 덮지 않는다", async () => {
    holdPuts = true;
    await open("/cart");
    await screen.findByLabelText("키보드 수량");
    click("키보드 하나 늘리기");
    await waitFor(() => expect(screen.getByLabelText("키보드 수량")).toHaveValue("2"));
    click("키보드 하나 늘리기");
    await waitFor(() => expect(screen.getByLabelText("키보드 수량")).toHaveValue("3"));
    expect(puts).toHaveLength(1);

    await act(async () => puts[0].respond());
    await waitFor(() => expect(puts).toHaveLength(2));
    expect(screen.getByLabelText("키보드 수량")).toHaveValue("3");
    await act(async () => puts[1].respond());
    expect(puts.map((p) => p.quantity)).toEqual([2, 3]);
    expect(screen.getByLabelText("키보드 수량")).toHaveValue("3");
  });

  it("저장 중에 주문하기를 누르면 저장이 끝난 뒤 그 수량으로 주문서를 연다", async () => {
    holdPuts = true;
    const router = await open("/cart");
    await screen.findByLabelText("키보드 수량");
    click("키보드 하나 늘리기");
    click("선택한 상품 2개 주문하기");
    await waitFor(() => expect(puts).toHaveLength(1));
    expect(router.state.location.pathname).toBe("/cart");
    // 기다리는 동안에는 선택도 수량도 바꿀 수 없다
    expect(screen.getByLabelText("키보드 선택")).toBeDisabled();
    expect(screen.getByLabelText("키보드 수량")).toBeDisabled();

    await act(async () => puts[0].respond());
    await screen.findByRole("list", { name: "주문 상품" });
    expect(screen.getByLabelText("키보드 수량")).toHaveValue("2");
  });

  it("저장에 실패하면 주문서를 열지 않는다", async () => {
    failPut = true;
    vi.spyOn(console, "error").mockImplementation(() => {});
    const router = await open("/cart");
    await screen.findByLabelText("키보드 수량");
    click("키보드 하나 늘리기");
    click("선택한 상품 2개 주문하기");
    expect(await screen.findByRole("alertdialog")).toBeInTheDocument();
    expect(router.state.location.pathname).toBe("/cart");
    // 알림을 본 뒤 다시 누르면 서버 수량으로 연다
    act(() => closeError());
    await waitFor(() => expect(screen.getByLabelText("키보드 수량")).toHaveValue("1"));
    click("선택한 상품 2개 주문하기");
    await screen.findByRole("list", { name: "주문 상품" });
  });

  it("직접 쓴 수량은 Enter 로 저장하고, 숫자가 아니면 원래 값으로 돌아간다", async () => {
    await open("/cart");
    const quantity = await screen.findByLabelText("키보드 수량");
    fireEvent.change(quantity, { target: { value: "7" } });
    fireEvent.keyDown(quantity, { key: "Enter" });
    await waitFor(() => expect(puts.map((p) => p.quantity)).toEqual([7]));

    fireEvent.change(quantity, { target: { value: "abc" } });
    fireEvent.blur(quantity);
    expect(quantity).toHaveValue("7");
    expect(puts).toHaveLength(1);
  });

  it("저장에 실패하면 알리고 서버 수량으로 되돌린다", async () => {
    failPut = true;
    vi.spyOn(console, "error").mockImplementation(() => {});
    await open("/cart");
    await screen.findByLabelText("키보드 수량");
    click("키보드 하나 늘리기");
    expect(await screen.findByRole("alertdialog")).toHaveTextContent(
      "장바구니를 바꾸지 못했습니다",
    );
    await waitFor(() => expect(screen.getByLabelText("키보드 수량")).toHaveValue("1"));
  });

  it("품절 상품은 고를 수 없고, 선택 삭제는 고른 것만 지운다", async () => {
    cart.push({ productId: SOLD_OUT, quantity: 1 });
    await open("/cart");
    await screen.findByRole("button", { name: "선택한 상품 2개 주문하기" });
    expect(screen.getByLabelText("모니터암 선택")).toBeDisabled();
    fireEvent.click(screen.getByLabelText("키보드 선택"));
    click("선택 삭제");
    await waitFor(() => expect(cart.map((i) => i.productId)).toEqual([KEYBOARD, SOLD_OUT]));
    expect(screen.queryByLabelText("마우스 선택")).not.toBeInTheDocument();
  });
});

describe("주문서", () => {
  it("바로 주문은 고른 상품 하나만, 고른 수량으로 보인다", async () => {
    await open(`/orders/new?productId=${MOUSE}&quantity=3`);
    const lines = await screen.findByRole("list", { name: "주문 상품" });
    expect(within(lines).getAllByRole("listitem")).toHaveLength(1);
    expect(screen.getByLabelText("마우스 수량")).toHaveValue("3");
  });

  it("재고보다 많이 고르면 주문할 수 있는 수량을 알리고, 0P 인 포인트 줄은 보이지 않는다", async () => {
    await open(`/orders/new?productId=${MOUSE}&quantity=60`);
    expect(await screen.findByText("50개까지 주문할 수 있습니다")).toBeInTheDocument();
    expect(screen.queryByText("-0P")).not.toBeInTheDocument();
    fireEvent.change(screen.getByLabelText("사용할 포인트"), { target: { value: "300" } });
    expect(screen.getByText("-300P")).toBeInTheDocument();
  });

  it("최소 주문 금액을 채우면 쿠폰을 받아 바로 적용하고 그 쿠폰으로 주문한다", async () => {
    await open(`/orders/new?productId=${MOUSE}&quantity=1`);
    await screen.findByText("이 주문에 쓸 수 있는 쿠폰이 없습니다.");
    expect(screen.queryByRole("button", { name: /받아서 쓰기/ })).not.toBeInTheDocument();

    click("마우스 하나 늘리기");
    fireEvent.click(await screen.findByRole("button", { name: "감사 쿠폰 받아서 쓰기" }));
    expect(await screen.findByTestId("coupon-discount")).toHaveTextContent("-3,000원");
    expect(screen.getByLabelText("쿠폰")).toHaveValue(MINE);
    expect(screen.queryByRole("button", { name: /받아서 쓰기/ })).not.toBeInTheDocument();
    // 쿠폰 받기는 주문을 보내지 않는다
    expect(orders).toHaveLength(0);

    click("주문하기");
    await waitFor(() => expect(orders).toHaveLength(1));
    expect(orders[0]).toMatchObject({ userCouponId: MINE });
  });

  it("받은 뒤 내 쿠폰을 다시 읽지 못해도 받은 쿠폰으로 주문한다", async () => {
    failMine = true;
    await open(`/orders/new?productId=${MOUSE}&quantity=2`);
    fireEvent.click(await screen.findByRole("button", { name: "감사 쿠폰 받아서 쓰기" }));
    expect(await screen.findByTestId("coupon-discount")).toHaveTextContent("-3,000원");
    click("주문하기");
    await waitFor(() => expect(orders).toHaveLength(1));
    expect(orders[0]).toMatchObject({ userCouponId: MINE });
  });

  it("고른 상품이 없으면 전체 상품 대신 안내를 보인다", async () => {
    await open("/orders/new");
    expect(await screen.findByText(/주문할 상품이 없습니다/)).toBeInTheDocument();
    expect(screen.queryByRole("button", { name: "주문하기" })).not.toBeInTheDocument();
  });
});
