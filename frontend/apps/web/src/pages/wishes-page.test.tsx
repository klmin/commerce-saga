import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { fireEvent, render, screen, waitFor } from "@testing-library/react";
import { closeError, ErrorAlertHost } from "@commerce/ui/error-alert";
import { MemoryRouter } from "react-router";
import { afterEach, beforeEach, expect, it, vi } from "vitest";

import { WishesPage } from "./wishes-page";

const id = (n: number) => `01900000-0000-7000-8000-${String(n).padStart(12, "0")}`;

let wished: string[];
let sent: string[];
let failStatus: number | undefined;

const json = (body: unknown, status = 200) =>
  new Response(JSON.stringify(body), {
    status,
    headers: { "Content-Type": status < 400 ? "application/json" : "application/problem+json" },
  });

function serve(input: string, init?: RequestInit): Response {
  const { pathname, searchParams } = new URL(input, "http://localhost");
  const method = init?.method ?? "GET";
  if (pathname === "/api/me") {
    return json({ userId: id(900), nickname: "나", roles: ["USER"] });
  }
  if (pathname === "/api/wishes") {
    return json({ productIds: wished });
  }
  if (pathname.startsWith("/api/wishes/")) {
    sent.push(`${method} ${pathname}`);
    if (failStatus) {
      return json({ status: failStatus, detail: "찜은 200개까지 할 수 있습니다." }, failStatus);
    }
    const product = pathname.split("/").at(-1)!;
    wished = wished.filter((w) => w !== product);
    if (method === "PUT") {
      wished = [product, ...wished];
    }
    return new Response(null, { status: 204 });
  }
  if (pathname === "/api/products/categories") {
    return json([]);
  }
  if (pathname === "/api/products") {
    const ids = searchParams.get("ids")!.split(",");
    return json({
      items: ids.map((productId, i) => ({
        id: productId,
        name: `상품 ${Number(productId.slice(-12))}`,
        description: "",
        price: 1_000,
        onSale: i !== 1,
      })),
    });
  }
  return json({ productId: pathname.split("/").at(-1), available: 5, reserved: 0 });
}

function open(cached?: string[]) {
  const client = new QueryClient({ defaultOptions: { queries: { retry: false } } });
  if (cached) {
    client.setQueryData(["wishes"], cached);
  }
  render(
    <QueryClientProvider client={client}>
      <MemoryRouter>
        <WishesPage />
        <ErrorAlertHost />
      </MemoryRouter>
    </QueryClientProvider>,
  );
}

beforeEach(() => {
  wished = [id(1), id(2)];
  sent = [];
  failStatus = undefined;
  vi.stubGlobal(
    "fetch",
    vi.fn((input: string, init?: RequestInit) => Promise.resolve(serve(input, init))),
  );
});

afterEach(() => {
  // 알림 창은 화면 밖(모듈)에 남아 다음 테스트의 화면을 가린다
  closeError();
  vi.unstubAllGlobals();
});

it("찜한 순서대로 보이고, 지워도 자리에 남아 다시 찜할 수 있다", async () => {
  open();
  const heart = await screen.findByRole("button", { name: "상품 1 찜" });
  expect(heart).toHaveAttribute("aria-pressed", "true");
  expect(screen.getAllByRole("heading", { level: 3 }).map((h) => h.textContent)).toEqual([
    "상품 1",
    "상품 2",
  ]);

  fireEvent.click(heart);
  await waitFor(() => expect(heart).toHaveAttribute("aria-pressed", "false"));
  await waitFor(() => expect(heart).toBeEnabled());
  expect(screen.getByRole("heading", { name: "상품 1" })).toBeInTheDocument();
  fireEvent.click(heart);
  await waitFor(() => expect(heart).toHaveAttribute("aria-pressed", "true"));
  expect(sent).toEqual([`DELETE /api/wishes/${id(1)}`, `PUT /api/wishes/${id(1)}`]);
});

it("판매가 중지된 상품은 담거나 주문할 수 없다", async () => {
  open();
  expect(await screen.findByRole("button", { name: "판매 중지" })).toBeDisabled();
  expect(screen.queryByRole("button", { name: "상품 2 장바구니 담기" })).not.toBeInTheDocument();
  expect(screen.getAllByRole("link", { name: "주문" })).toHaveLength(1);
});

it("실패하면 하트를 되돌리고 이유를 알린다", async () => {
  failStatus = 409;
  open();
  const heart = await screen.findByRole("button", { name: "상품 1 찜" });
  fireEvent.click(heart);
  expect(await screen.findByText("찜은 200개까지 할 수 있습니다.")).toBeInTheDocument();
  expect(heart).toHaveAttribute("aria-pressed", "true");
});

it("많으면 24개씩 나눠 보인다", async () => {
  wished = Array.from({ length: 30 }, (_, i) => id(i + 1));
  open();
  expect(await screen.findAllByRole("heading", { level: 3 })).toHaveLength(24);
  fireEvent.click(screen.getByRole("button", { name: "상품 더 보기" }));
  await waitFor(() => expect(screen.getAllByRole("heading", { level: 3 })).toHaveLength(30));
  expect(screen.queryByRole("button", { name: "상품 더 보기" })).not.toBeInTheDocument();
});

it("찜한 상품이 없으면 상품을 보러 가게 한다", async () => {
  wished = [];
  open();
  expect(await screen.findByRole("link", { name: "상품 보러 가기" })).toHaveAttribute("href", "/");
});

it("앞서 읽은 목록이 비어 있어도 다른 기기에서 찜한 상품이 다시 읽은 뒤 보인다", async () => {
  open([]);
  expect(await screen.findByRole("heading", { name: "상품 1" })).toBeInTheDocument();
  expect(screen.queryByText(/찜한 상품이 없습니다/)).not.toBeInTheDocument();
});
