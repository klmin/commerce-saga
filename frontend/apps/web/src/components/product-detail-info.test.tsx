import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { cleanup, fireEvent, render, screen, within } from "@testing-library/react";
import { afterEach, expect, it, vi } from "vitest";

import { ProductDetailInfo } from "./product-detail-info";

const ID = "01900000-0000-7000-8000-000000000006";

function open(fetchMock: () => Promise<Response>) {
  vi.stubGlobal("fetch", vi.fn(fetchMock));
  return render(
    <QueryClientProvider
      client={new QueryClient({ defaultOptions: { queries: { retry: false } } })}
    >
      <ProductDetailInfo productId={ID} />
    </QueryClientProvider>,
  );
}

const json = (body: unknown) => Promise.resolve(new Response(JSON.stringify(body)));

afterEach(() => {
  cleanup();
  vi.unstubAllGlobals();
});

it("상세 설명은 글자 그대로, 상품 정보는 적은 순서대로 보인다", async () => {
  open(() =>
    json({
      body: "첫 줄\n<b>둘째</b> 줄",
      specs: [
        { name: "용량", value: "1.7L" },
        { name: "소재", value: "스테인리스" },
      ],
    }),
  );
  const body = await screen.findByRole("region", { name: "상세 설명" });
  expect(within(body).getByText(/첫 줄/).textContent).toBe("첫 줄\n<b>둘째</b> 줄");
  const specs = screen.getByRole("region", { name: "상품 정보" });
  expect(
    within(specs)
      .getAllByRole("term")
      .map((t) => t.textContent),
  ).toEqual(["용량", "소재"]);
  expect(
    within(specs)
      .getAllByRole("definition")
      .map((t) => t.textContent),
  ).toEqual(["1.7L", "스테인리스"]);
});

it("내용이 없는 상품은 제목도 보이지 않는다", async () => {
  const { container } = open(() => json({ body: "", specs: [] }));
  await vi.waitFor(() => expect(container).toBeEmptyDOMElement());
});

it("못 읽으면 다시 시도할 수 있다", async () => {
  let failed = false;
  open(() => {
    if (!failed) {
      failed = true;
      return Promise.resolve(new Response("", { status: 500 }));
    }
    return json({ body: "설명", specs: [] });
  });
  fireEvent.click(await screen.findByRole("button", { name: /다시/ }));
  expect(await screen.findByText("설명")).toBeInTheDocument();
});
